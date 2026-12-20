(() => {
  const book = document.getElementById('book');
  const viewport = document.getElementById('viewport');
  let page = 0, total = 1, paged = true, rtl = false, ready = false;
  let restore = null;
  let lastReportedPage = -1;
  let searchTarget = null, pageTarget = null, searchModel = null;
  let transition = 'none', animationNodes = [], configureSequence = 0;
  function clearAnimation() {
    animationNodes.forEach(node => { if(node.getAnimations) node.getAnimations().forEach(a=>a.cancel()); node.remove(); });
    animationNodes=[];
  }
  function snapshot() {
    const layer=document.createElement('div');
    Object.assign(layer.style,{position:'fixed',inset:'0',overflow:'hidden',pointerEvents:'none',
      background:document.body.style.backgroundColor,zIndex:'10',backfaceVisibility:'hidden'});
    const copy=book.cloneNode(true);
    copy.querySelectorAll('script').forEach(node=>node.remove());
    layer.appendChild(copy);
    document.body.appendChild(layer);
    animationNodes.push(layer);
    return layer;
  }
  const elements = [...book.querySelectorAll('p,h1,h2,h3,h4,li,blockquote,section,img,nav')];
  const paragraphs = elements.filter(e => e.matches('p,h1,h2,h3,li'));
  const illustrations = [...book.querySelectorAll('img[id^="illustration-"],section.fixed[id^="page-"]')];
  elements.forEach((element, index) => {
    if (!element.id) element.id = 'reader-element-' + index;
  });
  function hideEmptyChapters() {
    book.querySelectorAll('.chapter').forEach(element => {
      if (!element.textContent.trim() && !element.querySelector('img:not([hidden]),svg')) element.hidden = true;
    });
  }
  function hasContent(element) {
    if (!element || element.closest('[hidden]') || !element.getClientRects().length) return false;
    if (element.textContent.trim()) return true;
    const images = element.tagName === 'IMG' ? [element] : [...element.querySelectorAll('img')];
    return images.some(image => !image.hidden && (!image.complete || image.naturalWidth > 0));
  }
  // Use real text rectangles: a section spanning many columns has a bounding box
  // that also covers empty pages. The cover and generated TOC are not the text start.
  function firstTextPage() {
    const walker = document.createTreeWalker(book, NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      const node = walker.currentNode;
      if (!node.textContent.trim() || node.parentElement.closest('[hidden],#contents')) continue;
      const range = document.createRange();
      range.selectNodeContents(node);
      const rect = [...range.getClientRects()].find(r => r.width > 0 && r.height > 0);
      if (rect) return paged ? Math.max(0, Math.floor((rect.left + page * innerWidth + 1) / innerWidth))
        : Math.max(0, Math.floor((rect.top + viewport.scrollTop) / viewport.clientHeight));
    }
    // Image-only documents are valid. A cover or generated TOC alone is
    // not evidence that a text publication rendered successfully.
    const image = [...book.querySelectorAll('img,svg')].find(e =>
      !e.closest('[hidden],#contents') && (e.tagName !== 'IMG' || !e.complete || e.naturalWidth));
    return image ? positionOf(image) : null;
  }
  hideEmptyChapters();
  const positionOf = element => {
    const rect = element.getBoundingClientRect();
    return paged ? Math.floor((rect.left + page * innerWidth + 1) / innerWidth)
      : Math.floor((rect.top + viewport.scrollTop) / viewport.clientHeight);
  };
  function locator() {
    const visible = e => {
      const rect = e.getBoundingClientRect();
      return rect.right > 0 && rect.left < innerWidth && rect.bottom > 0 && rect.top < innerHeight;
    };
    const text = paragraphs.find(visible) || elements.find(visible);
    return { version: 3, id: text ? text.id : '', page, ratio: page / Math.max(1,total-1),
      within: text ? page - positionOf(text) : 0 };
  }
  function report() {
    if (!ready) return;
    if (!paged) {
      const end = viewport.scrollHeight - viewport.clientHeight;
      page = end > 0 && viewport.scrollTop >= end - 1 ? total - 1 : Math.floor(viewport.scrollTop / viewport.clientHeight);
    }
    if (page === lastReportedPage) return;
    lastReportedPage = page;
    Reader.position(JSON.stringify(locator()), page, total);
  }
  function show(next, animate=false) {
    next=Number.isFinite(next) ? Math.round(next) : 0;
    next=Math.max(0,Math.min(total-1,next));
    const previous=page;
    clearAnimation();
    const animated=animate && paged && next!==previous && transition!=='none' && Element.prototype.animate;
    const outgoing=animated ? snapshot() : null;
    page = next;
    if(paged) book.style.transform = 'translateX(' + (-page*innerWidth) + 'px)';
    else viewport.scrollTop = page * viewport.clientHeight;
    // WebView can scroll an overflow:hidden container after focus/selection.
    // Pagination already moves the book; an additional scroll would hide its text.
    viewport.scrollLeft = 0;
    report();
    if(outgoing) {
      const direction=next>previous ? 1 : -1;
      const timing={duration:240,easing:'ease-out',fill:'forwards'};
      const animations=[];
      if(transition==='overlay' || transition==='slide') {
        const incoming=snapshot();
        animations.push(incoming.animate([{transform:'translateX('+direction*100+'%)'},{transform:'translateX(0)'}],timing));
      }
      if(transition==='reveal' || transition==='slide') {
        animations.push(outgoing.animate([{transform:'translateX(0)'},{transform:'translateX('+(-direction*100)+'%)'}],timing));
      } else if(transition==='flip') {
        outgoing.style.transformOrigin=direction>0 ? 'left center' : 'right center';
        animations.push(outgoing.animate([{transform:'perspective(1400px) rotateY(0deg)',filter:'brightness(1)'},
          {transform:'perspective(1400px) rotateY('+(-direction*100)+'deg)',filter:'brightness(.5)'}],timing));
      }
      const layers=animationNodes.slice();
      Promise.all(animations.map(a=>a.finished.catch(()=>{}))).then(()=>layers.forEach(node=>node.remove()));
    }
  }
  function index() {
    if(innerWidth<1 || innerHeight<1) return;
    clearAnimation();
    const saved = restore || (ready ? locator() : {});
    book.style.transform = '';
    viewport.scrollLeft = 0;
    page = 0;
    total = Math.max(1, paged ? Math.ceil((book.scrollWidth-1)/innerWidth) : Math.ceil(viewport.scrollHeight/viewport.clientHeight));
    const start = firstTextPage();
    if (start === null) {
      ready = false;
      Reader.empty();
      return;
    }
    lastReportedPage = -1;
    restore = null;
    ready = true;
    const target = document.getElementById(saved.id);
    const foundRange = searchTarget ? searchRange(searchTarget.start, searchTarget.end) : null;
    show(foundRange ? pageForRange(foundRange) : pageTarget !== null ? pageTarget
      : target && hasContent(target) ? positionOf(target) + (Number(saved.within) || 0)
      : Number(saved.ratio) > 0 ? Math.round(Number(saved.ratio)*(total-1))
      : start);
    // Android only needs illustration pages. Resolve chapter links on demand.
    const locations = {};
    illustrations.forEach(e => { locations[e.id] = positionOf(e); });
    Reader.index(JSON.stringify(locations));
  }
  let timer;
  function reflow() { clearTimeout(timer); timer = setTimeout(index,80); }
  window.configureReader = function(options) {
    const sequence=++configureSequence;
    clearAnimation();
    restore = ready ? locator() : options.location;
    ready = false;
    paged = options.paged;
    transition = options.mode || 'none';
    rtl = options.rtl;
    document.body.classList.toggle('scroll',!paged);
    document.body.style.backgroundColor = options.background;
    document.body.style.color = options.foreground;
    const size = Number(options.size), spacing = Number(options.spacing);
    document.documentElement.style.setProperty('--font-size',(Number.isFinite(size) && size > 0 ? Math.max(14,Math.min(36,size)) : 18)+'px');
    document.documentElement.style.setProperty('--line-height',Number.isFinite(spacing) && spacing > 0 ? Math.max(1,Math.min(2.2,spacing)) : 1.35);
    document.documentElement.style.setProperty('--font-family',options.font);
    document.documentElement.style.setProperty('--page-margin',Math.max(0,Number(options.margin)||0)+'px');
    book.style.hyphens=options.hyphenation ? 'auto' : 'manual';
    book.style.webkitHyphens=options.hyphenation ? 'auto' : 'manual';
    if(paged) viewport.scrollTop=0;
    document.documentElement.style.setProperty('--page-height',innerHeight+'px');
    document.documentElement.style.setProperty('--page-width',innerWidth+'px');
    document.body.classList.toggle('fit-width',options.fitWidth);
    document.getElementById('custom-font').textContent = options.customFont
      ? "@font-face{font-family:Custom;font-display:swap;src:url('https://reader.local/custom-font?name=" + encodeURIComponent(options.fontToken) + "');}" : '';
    const fontsReady = document.fonts ? document.fonts.ready : Promise.resolve();
    Promise.race([fontsReady,new Promise(resolve=>setTimeout(resolve,300))]).then(() => {
      if(sequence!==configureSequence) return;
      reflow();
      fontsReady.then(()=>{if(sequence===configureSequence && ready){restore=locator();reflow();}});
    });
  };
  function clearSearchTarget() { searchTarget=null; pageTarget=null; }
  window.readerJump = id => {
    clearSearchTarget();
    const target = document.getElementById(id);
    if (target && book.contains(target)) show(positionOf(target));
  };
  window.readerRestore = value => { clearSearchTarget(); restore=value; index(); };
  window.readerSelection = () => {
    const selection = getSelection();
    const text = selection ? selection.toString() : '';
    return JSON.stringify({text,location:locator()});
  };
  window.readerClearSelection = () => { const selection=getSelection(); if(selection) selection.removeAllRanges(); };
  window.readerTurn = forward => { clearSearchTarget(); show(page + ((rtl ? !forward : forward) ? 1 : -1),true); };
  // Keep the text and offsets separate from layout: finding a word must not
  // modify the book DOM or invalidate saved reader anchors.
  function getSearchModel() {
    if (searchModel) return searchModel;
    const spans=[], parts=[];
    let length=0, previousBlock=null;
    const walker=document.createTreeWalker(book,NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT,{
      acceptNode(node) {
        if (node.nodeType===Node.ELEMENT_NODE && (node.hidden || node.id==='contents' || /^(SCRIPT|STYLE)$/.test(node.tagName))) return NodeFilter.FILTER_REJECT;
        return NodeFilter.FILTER_ACCEPT;
      }
    });
    while(walker.nextNode()) {
      const node=walker.currentNode;
      if(node.nodeType===Node.ELEMENT_NODE) {
        if(node.tagName==='BR') { parts.push('\n'); length++; }
        continue;
      }
      if(!node.data) continue;
      const block=node.parentElement.closest('p,h1,h2,h3,h4,h5,h6,li,td,th,div,section,blockquote,pre');
      if(block!==previousBlock && length) { parts.push('\n'); length++; }
      previousBlock=block;
      spans.push({node,start:length,end:length+node.data.length});
      parts.push(node.data); length+=node.data.length;
    }
    searchModel={text:parts.join(''),spans};
    return searchModel;
  }
  function searchRange(start,end) {
    const model=getSearchModel();
    let lo=0, hi=model.spans.length;
    while(lo<hi) {
      const mid=(lo+hi)>>>1;
      if(model.spans[mid].end<=start) lo=mid+1; else hi=mid;
    }
    const first=model.spans[lo];
    if(!first || first.start>=end) return null;
    let last=first;
    for(let i=lo+1;i<model.spans.length && model.spans[i].start<end;i++) last=model.spans[i];
    const range=document.createRange();
    range.setStart(first.node,Math.max(0,start-first.start));
    range.setEnd(last.node,Math.min(last.node.length,end-last.start));
    return range;
  }
  function pageForRange(range) {
    const rect=[...range.getClientRects()].find(r=>r.width>0 && r.height>0);
    if(!rect) return 0;
    const value=paged ? Math.floor((rect.left+page*innerWidth+1)/innerWidth)
      : Math.floor((rect.top+viewport.scrollTop)/viewport.clientHeight);
    return Math.max(0,Math.min(total-1,value));
  }
  window.readerSearch = (query,offset=0,limit=60) => {
    const model=getSearchModel(), text=model.text;
    const words=String(query||'').trim().split(/\s+/).filter(Boolean);
    if(!words.length) return JSON.stringify({items:[],total:0,hasText:!!text.trim()});
    const escaped=words.map(word=>word.replace(/[.*+?^${}()|[\]\\]/g,'\\$&')).join('\\s+');
    const pattern=new RegExp(escaped,'gi'), items=[];
    let match, count=0;
    offset=Math.max(0,Math.floor(Number(offset)||0));
    limit=Math.max(1,Math.min(100,Math.floor(Number(limit)||60)));
    while((match=pattern.exec(text))!==null) {
      if(count>=offset && items.length<limit) {
        const start=match.index, end=start+match[0].length, range=searchRange(start,end);
        if(range) items.push({start,end,page:pageForRange(range)+1,
          text:(start>65?'…':'')+text.slice(Math.max(0,start-65),Math.min(text.length,end+100)).replace(/\s+/g,' ')+(end+100<text.length?'…':'')});
      }
      count++;
    }
    return JSON.stringify({items,total:count,hasText:!!text.trim()});
  };
  window.readerGoToPage = value => {
    searchTarget=null;
    pageTarget=Math.max(0,Math.min(total-1,Math.round(Number(value)||1)-1));
    show(pageTarget);
  };
  window.readerOpenSearchResult = (start,end) => {
    const range=searchRange(start,end);
    if(!range) return;
    pageTarget=null; searchTarget={start,end};
    show(pageForRange(range));
  };
  let startX=0,startY=0,startTime=0;
  document.addEventListener('touchstart', event => {
    clearSearchTarget();
    const t=event.touches[0]; startX=t.clientX; startY=t.clientY; startTime=Date.now();
  },{passive:true});
  document.addEventListener('touchend', event => {
    if(getSelection() && getSelection().toString()) return;
    const t=event.changedTouches[0], dx=t.clientX-startX, dy=t.clientY-startY;
    if(Math.abs(dx)>55 && Math.abs(dx)>Math.abs(dy)*1.5 && paged) {
      event.preventDefault(); window.readerTurn(dx<0); return;
    }
  },{passive:false});
  document.addEventListener('click', event => {
    if(getSelection() && getSelection().toString()) return;
    const link=event.target.closest('a');
    if(link) {
      event.preventDefault();
      const id=(link.getAttribute('href')||'').replace(/^#/,'');
      if(!id) return;
      if(window.readerNoteIds.includes(id)) Reader.footnote(id);
      else window.readerJump(id);
      return;
    }
    if(Date.now()-startTime > 500 && Date.now()-startTime < 2000) return;
    if(event.clientX < innerWidth*.23) window.readerTurn(false);
    else if(event.clientX > innerWidth*.77) window.readerTurn(true);
    else Reader.menu();
  });
  viewport.addEventListener('scroll', () => { if(!paged) report(); },{passive:true});
  window.addEventListener('resize',()=>{
    if(!configureSequence || !innerHeight || !innerWidth) return;
    if(ready) restore=locator();
    document.documentElement.style.setProperty('--page-height',innerHeight+'px');
    document.documentElement.style.setProperty('--page-width',innerWidth+'px');
    reflow();
  });
  book.querySelectorAll('img').forEach(image => {
    const changed = () => {
      if (ready && !restore) restore=locator();
      if (image.complete && !image.naturalWidth) {
        image.hidden=true;
        hideEmptyChapters();
      }
      if (ready) reflow();
    };
    image.addEventListener('load',changed);
    image.addEventListener('error',changed);
    if (image.complete) changed();
  });
  Reader.loaded();
})();

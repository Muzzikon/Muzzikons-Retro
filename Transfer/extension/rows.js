// Read rendered credits only, in the isolated extension world.
if (!globalThis.retroList) globalThis.retroList=(()=>{
  const rows=new Map();
  const selector='.audio_row,[data-testid="audio_row"],[data-testid="music_track"],.AudioRow';
  let observer,timer,expires,address=location.href,invalid=0;
  const clean=s=>(s||'').replace(/\s+/g,' ').trim();
  const read=(node,sel)=>clean(node.querySelector(sel)?.innerText);
  function collect(){
    if(location.href!==address){reset();return}
    invalid=0;
    for(const node of document.querySelectorAll(selector)){
      if(!node.getClientRects().length||node.closest('aside,header,footer,[aria-hidden="true"]'))continue;
      const artist=read(node,'.audio_row__performers,[data-testid="audio_artist"],.AudioRow__artists');
      let title=read(node,'.audio_row__title_inner,[data-testid="audio_title"],.AudioRow__title');
      const version=read(node,'.audio_row__title_extra,.audio_row__subtitle');
      if(!title)title=read(node,'.audio_row__title');
      if(version&&title&&!title.includes(version))title+=' '+version;
      if(!artist||!title||artist.length+title.length>1023||/[:]\x2f\x2f|[<>\\]/.test(artist+title)||[artist,title].some(v=>/^[=+@-]/.test(v))){invalid++;continue}
      rows.set(artist+'\t'+title,[artist,title]);
      if(rows.size>20000){stop();return}
    }
  }
  function stop(){observer?.disconnect();observer=null;clearTimeout(timer);clearTimeout(expires);timer=null}
  function reset(){stop();rows.clear();invalid=0;address=location.href}
  return action=>{
    if(action==='clear'||location.href!==address)reset();
    if(action==='start'&&!observer){
      observer=new MutationObserver(()=>{if(!timer)timer=setTimeout(()=>{timer=null;collect()},400)});
      observer.observe(document.body,{subtree:true,childList:true,characterData:true});
      expires=setTimeout(stop,15*60*1000);
    }
    if(observer)collect();
    if(action==='stop')stop();
    return {rows:[...rows.values()],invalid,active:!!observer,error:observer&&!rows.size?'Подписи пока не найдены. Проверьте страницу и прокрутите список.':''};
  };
})();
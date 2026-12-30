'use strict';
const el=id=>document.getElementById(id);
let result=[];
async function run(action){
  try {
    const [tab]=await chrome.tabs.query({active:true,currentWindow:true});
    const url=new URL(tab.url);
    if(url.protocol!=='https:'||!['vk.com','vk.ru','www.vk.com','www.vk.ru','m.vk.com','m.vk.ru'].includes(url.hostname)) throw Error();
    await chrome.scripting.executeScript({target:{tabId:tab.id},files:['rows.js']});
    const [{result:res}]=await chrome.scripting.executeScript({target:{tabId:tab.id},func:op=>globalThis.retroList(op),args:[action]});
    if(!res)throw Error();
    result=res.rows;
    el('info').textContent=res.error|| (res.active?'Сбор идёт · ':'Собрано · ')+result.length+'  /  пропущено '+res.invalid;
    el('collect').textContent=res.active?'Завершить сбор':result.length?'Продолжить сбор':'Собрать треки';
    el('collect').onclick=()=>run(res.active?'stop':'start');
    el('tracks').replaceChildren(...result.slice(0,100).map(([artist,title])=>{const li=document.createElement('li');li.textContent=artist+' — '+title;return li}));
    if(result.length>100)el('info').textContent+=' · показаны первые 100';
    el('save').hidden=!result.length;
    el('clear').hidden=!result.length&&!res.active;
  } catch {
    el('info').textContent='Откройте страницу музыки на vk.com или vk.ru и снова нажмите значок расширения.';
    el('save').hidden=true;el('collect').disabled=true;
  }
}
el('clear').onclick=()=>run('clear');
el('save').onclick=async()=>{
  await run('stop');
  if(!result.length||el('save').hidden)return;
  const blob=new Blob(['Artist\tTitle\n'+result.map(r=>r.join('\t')).join('\n')],{type:'text/tab-separated-values;charset=utf-8'});
  if(blob.size>2097152||result.length>20000){el('info').textContent='Слишком большой список. Соберите его по частям.';return}
  const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='Retro-VK.tsv';a.click();
  setTimeout(()=>URL.revokeObjectURL(a.href),30000);
};
run('status');
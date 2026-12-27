'use strict';
const $ = id => document.getElementById(id);
const set = (id,text) => { $(id).textContent=text; };
const show = (id,on) => { $(id).hidden=!on; };
const uid = () => Array.from(crypto.getRandomValues(new Uint8Array(16)), n=>n.toString(16).padStart(2,'0')).join('');
const delay = ms => new Promise(r=>setTimeout(r,ms));
const notice = text=>set('notice', text);
const nav=document.querySelector('nav');
let visit=sessionStorage.getItem('visit') || '', state={}, page='send', viewId=0;
const invitation=location.hash.slice(1);
if(invitation) history.replaceState(null,'','/');
function button(title,run,style=''){
  const el=document.createElement('button');
  el.textContent=title; el.className=style; el.onclick=run; return el;
}
function node(name,text='',style=''){
  const el=document.createElement(name);
  el.textContent=text; el.className=style; return el;
}
function tab(name){
  page=name; viewId++;
  nav.querySelectorAll('button').forEach(el=>{
    const active=el.dataset.page===name;
    el.setAttribute('aria-pressed',String(active)); show(el.dataset.page,active && !!visit);
  });
  render();
}
nav.querySelectorAll('button').forEach(b=>b.onclick=()=>tab(b.dataset.page));
function logout(message){
  visit=''; state={}; sessionStorage.removeItem('visit');
  apkQueue.length=0; $('files').value=''; $('entry').value=''; set('filename','');
  queueKey=optionsKey=''; $('upcoming').replaceChildren(); displayApk(); choices(); notice('');
  $('history').replaceChildren(); show('empty',true); show('login',true); show('leave',false);
  nav.hidden=true; $('connect').disabled=false;
  set('status','Guest access'); set('instructions',message);
  tab('send');
}
async function api(path,body,signal){
  const token=visit;
  const options={headers:{'X-ATVRelay':'1'},cache:'no-store',redirect:'error',signal};
  if (token) options.headers.Authorization='Bearer '+token;
  if (body!==undefined){
    options.method='POST'; options.headers['Content-Type']='application/json';
    options.body=JSON.stringify(body);
  }
  const r=await fetch('/v1/'+path,options);
  if(r.status===401 && token===visit) logout('This visit ended. Check the TV before sending again.');
  const data=await r.json();
  if(!r.ok) throw new Error(data.error||'TV unavailable');
  return data;
}
function ready(){
  sessionStorage.setItem('visit',visit); show('login',false); show('leave',true);
  nav.hidden=false; notice(''); set('status','Connected'); tab('send'); refresh();
}
async function connect(invite){
  $('connect').disabled=true;
  const request={name:'Browser',operationId:uid(),invite};
  try{
    let r;
    try { r=await api('visits',request); }
    catch(e){ if(!(e instanceof TypeError))throw e; r=await api('visits',request); }
    while(r.pending){
      set('instructions','Request '+r.code+' · Choose Allow once on the TV or a trusted phone.');
      await delay(1100); r=await api('poll',{pending:r.pending});
    }
    if(!r.token) throw new Error('Visit unavailable');
    visit=r.token; set('tv',r.name); ready();
  }catch(e){ logout(e.message+' Choose Connect to try again.'); }
}
$('connect').onclick=()=>connect('');
$('leave').onclick=async()=>{
  try{await api('leave',{});}catch{}
  logout('Disconnected. Connect again for a new visit.');
};
let refreshing=false;
async function refresh(){
  if(!visit || refreshing)return;
  const owner=visit; refreshing=true;
  try{
    const next=await api('state');
    if(visit!==owner)return;
    if(next.busy!==state.busy || next.busyDefault!==state.busyDefault) choices(next);
    state=next; set('tv',state.name); set('status','Connected'); render();
  }catch(e){ if(visit)set('status','Reconnecting…'); }
  finally {refreshing=false;}
}
setInterval(()=>{if(!document.hidden)refresh();},1500);
document.addEventListener('visibilitychange',()=>{if(!document.hidden)refresh();});
window.addEventListener('online',refresh);
function bytes(n){ return n>1048576?(n/1048576).toFixed(1)+' MB':Math.ceil(n/1024)+' KB'; }
function choices(s=state){
  const text=$('entry').value.trim();
  let url;
  if(!/\s/.test(text))try{const u=new URL(text);if(/^https?:$/.test(u.protocol))url=u;}catch{}
  const body=url ? {kind:'url',url:url.href,title:url.hostname} : {kind:'text',text,title:text.slice(0,52)};
  const actions=$('choices'); actions.replaceChildren();
  const option=(label,action,primary=false)=>{
    const b=button(label,()=>{
      if(url && (url.username||url.password)){notice('Use a URL without login details.');return;}
      submit({...body,action,ifIdle:action==='play'&&!s.busy});
      $('entry').value=''; choices();
    },primary?'primary':'');
    actions.append(b); b.disabled=!text;
  };
  if(url?.protocol==='https:'){
    const playFirst=!s.busy||s.busyDefault==='play';
    if(playFirst)option('Play now','play',true);
    if(s.busy)option('Add to queue','queue',s.busyDefault==='queue');
    if(!playFirst)option('Play now','play');
    if(s.busy)option('Play next','next');
    option('Download to TV','download');
  }
  if(url)option('Open on TV','open');
  option('Send to Inbox','send',!url);
}
$('entry').addEventListener('input',()=>choices());
const apkQueue=[];
function pick(files){
  for(const f of files){
    if(/\.apk$/i.test(f.name)||f.type==='application/vnd.android.package-archive') apkQueue.push(f);
    else sendFile(f,'send');
  }
  displayApk();
}
function displayApk(){
  const apk=apkQueue[0];
  show('browse',!apk); show('apk',!!apk);
  if(apk)set('filename',apk.name+' · '+bytes(apk.size));
}
function sendFile(file,action) {
  submit({action,kind:'file',size:file.size,mime:file.type,title:file.name},file);
}
$('save').onclick=()=>{sendFile(apkQueue.shift(),'send');displayApk();};
$('install').onclick=()=>{sendFile(apkQueue.shift(),'install');displayApk();};
$('dismiss').onclick=()=>{apkQueue.shift();displayApk();};
$('browse').onclick=()=>$('files').click();
$('files').onchange=()=>{pick($('files').files);$('files').value='';};
for(const event of ['dragenter','dragover','dragleave','drop']){
  document.addEventListener(event,e=>{
    if(!e.dataTransfer.types.includes('Files'))return;
    e.preventDefault();
    if(!visit||page!=='send')return;
    $('drop').classList.toggle('over',event==='dragenter'||event==='dragover');
    if(event==='drop')pick(e.dataTransfer.files);
  });
}
function submit(body,file){
  const owner=visit, view=viewId;
  notice(''); show('empty',false);
  body.operationId=uid();
  const row=node('div','','row'), progress=node('span','Sending…','task');
  const title=node('strong',body.title); row.append(title,progress); $('history').prepend(row);
  let id='',xhr,cancelled=false;
  function put(){
    return new Promise((resolve,reject)=>{
      xhr=new XMLHttpRequest();
      xhr.open('PUT','/v1/items/'+id+'/content');
      xhr.setRequestHeader('Authorization','Bearer '+owner);
      xhr.setRequestHeader('X-ATVRelay','1');
      xhr.setRequestHeader('Content-Type','application/octet-stream');
      xhr.upload.onprogress=e=>{progress.textContent=e.loaded===file.size?'Waiting for TV…':'Sending · '+Math.floor(e.loaded*100/file.size)+'%';};
      xhr.responseType='json';
      xhr.onload=()=>xhr.status===200 && xhr.response ? resolve(xhr.response):reject(new Error(xhr.response?.error||'Upload interrupted'));
      xhr.onerror=xhr.onabort=()=>reject(new Error('Transfer interrupted'));
      xhr.send(file);
    });
  }
  const cancel=button('Cancel',async()=>{
    cancelled=true; xhr?.abort();
    if(id && owner===visit) await api('items/'+id+'/cancel',{}).catch(()=>{});
    progress.textContent='Cancelled'; cancel.remove();
  });
  const retry=button('Retry',()=>run());
  async function run(){
    if(visit!==owner)return;
    retry.remove(); cancelled=false; progress.textContent='Sending…';
    try{
      let r=id?await api('items/'+id):await api('items',body);
      if(owner!==visit)return;
      id=r.id;
      if(['upload','receiving','downloading'].includes(r.status))row.append(cancel);
      if(file && ['upload','failed'].includes(r.status)) r=await put();
      while(!cancelled && visit===owner && ['receiving','downloading','waiting'].includes(r.status)){
        progress.textContent=r.message || (r.status==='downloading'?'Downloading on TV · ':'Receiving · ')+bytes(r.bytes);
        if(r.status==='waiting')cancel.remove();
        await delay(1200); r=await api('items/'+id);
      }
      if(cancelled || owner!==visit)return;
      cancel.remove();
      const labels={received:'Saved to Inbox',opened:'Sent to Android',playing:'Play requested',queued:'Added to queue',installed:'Installed',removed:'Removed on TV',cancelled:'Cancelled'};
      progress.textContent=r.message || labels[r.status] || r.status;
      if(r.status==='failed' && file && !r.message.includes('install'))row.append(retry);
      if(['starting','playing'].includes(r.status)){
        for(let i=0;i<45 && owner===visit && view===viewId;i++){
          await refresh();
          if(state.current===id && (state.outputActive ?? state.playing)){progress.textContent='Playing'; tab('remote');break;}
          if(state.current===id && state.message)progress.textContent=state.message;
          await delay(650);
        }
      }
    }catch(e){
      cancel.remove();
      if(!cancelled && owner===visit){progress.textContent=e.message+' · Check the TV or retry.';row.append(retry);}
    }
  }
  run();
}
function time(ms){
  const t=Math.max(0,Math.floor(ms/1000))||0;
  return Math.floor(t/60)+':'+String(t%60).padStart(2,'0');
}
async function command(command,value,id=state.current,revision=state.revision){
  const body={command,id,revision,value,operationId:uid()};
  try { notice(''); state=await api('control',body); render(); }
  catch(e){notice(e.message);refresh();}
}
let queueKey='', optionsKey='';
function render(){
  if(page==='queue'){
    const key=JSON.stringify([state.revision,state.queue]);
    if(key===queueKey)return;
    queueKey=key;
    const box=$('upcoming'); box.replaceChildren();
    const list=state.queue||[];
    const rev=state.revision;
    if(!list.length)box.append(node('p','Nothing queued'));
    for(const item of list){
      const row=node('div','','row'), actions=node('div','','actions');
      const label=button(item.title+(item.needsPhone?' · Needs phone':''),()=>{actions.hidden=!actions.hidden;},'label');
      actions.hidden=true;
      for(const [cmd,text] of Object.entries({start:'Play now',first:'Play next',up:'Move up',down:'Move down',remove:'Remove'}))
        actions.append(button(text,()=>command(cmd,undefined,item.id,rev)));
      row.append(label,actions);box.append(row);
    }
    if(list.length)box.append(button('Clear upcoming',()=>{if(confirm('Clear these upcoming videos?'))command('clear',undefined,'',rev);}));
    return;
  }
  if(page!=='remote')return;
  set('title',state.title||'Nothing playing'); set('playerMessage',state.message||'');
  const embedded=state.player==='embedded';
  set('details',embedded?'Embedded player':state.current?[state.player,state.route].filter(Boolean).join(' · '):'');
  if(embedded && !state.canControl)set('playerMessage','Use the TV remote or the paired phone D-pad.');
  $('toggle').disabled=embedded && !state.canControl;
  $('forward').disabled=$('rewind').disabled=!state.seekable;
  show('transport',!!state.current); set('toggle',state.playing?'Pause':'Play');
  if(!state.current)return;
  for(const id of ['seek','volume'])if(document.activeElement!==$(id)){
    const seek=id==='seek';
    $(id).max=seek?Math.max(1,state.duration):100;
    $(id).value=seek?state.position:state.volume;
    $(id).dataset.item=state.current;
  }
  $('seek').disabled=!state.seekable;show('sound',state.volume>=0);
  set('volumeLabel',state.volumeTarget||'Volume');
  set('elapsed',time(state.position));set('length',state.live?'Live':time(state.duration));
  const key=JSON.stringify([state.current,state.tracks,state.speed,state.player,state.live,state.canControl]);
  if(optionsKey===key)return;
  optionsKey=key;
  const box=$('options');box.replaceChildren();
  const id=state.current;
  function select(label,cmd,items){
    if(!items.length)return;
    const control=node('select');control.setAttribute('aria-label',label);
    for(const t of items)control.add(new Option(t.label,t.id,false,t.selected));
    control.onchange=()=>command(cmd,control.value,id);
    const l=node('label',label+' ');l.append(control);box.append(l);
  }
  for(const type of ['quality','audio','captions'])select(type,'track',(state.tracks||[]).filter(t=>t.type===type));
  if(!embedded || state.canControl)select('Speed','speed',[.5,.75,1,1.25,1.5,2].map(n=>({id:n,label:n+'×',selected:n===state.speed})));
  if(!embedded)select('Player','player',['exo','mpv'].map(n=>({id:n,label:n==='exo'?'ExoPlayer':'mpv',selected:n===state.player})));
  if(state.live)box.append(button('Go live',()=>command('live',null,id)));
}
document.querySelectorAll('[data-act]').forEach(b=>b.onclick=()=>command(b.dataset.act));
$('toggle').onclick=()=>command(state.playing?'pause':'play');
$('rewind').onclick=()=>command('seek',Math.max(0,state.position-10000));
$('forward').onclick=()=>command('seek',state.position+10000);
for(const name of ['volume','seek']){
  const field=$(name);
  field.onchange=()=>{command(name,Number(field.value),field.dataset.item);field.blur();};
}
choices();
if(invitation){visit='';sessionStorage.removeItem('visit');connect(invitation);}
else if(visit)ready();
else api('info').then(r=>set('tv',r.name)).catch(()=>notice('Open ATVRelay on the TV.'));

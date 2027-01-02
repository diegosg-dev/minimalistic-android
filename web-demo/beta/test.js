const tasks = [
  ['Home','home','Find Gmail, open it and get back home. Then try opening Travel.','What did you notice first? Was anything hard to find?', ['clear']],
  ['Opening Instagram','ask-limit','Try opening Instagram for five minutes. Watch what happens before it opens.','How did the pause feel? Was the choice clear?', ['unslow '+IG,'slow '+IG,'clear','launch '+IG]],
  ['Time’s up','time-up','Your session just ended. Try to close the app, then consider how you would ask for more time.','Which action stood out? What would you change?', ['runout']],
  ['Blocked apps','blocked','Try opening Spotify while it’s blocked. Figure out when you can use it again.','Could you tell why the app was blocked?', ['block com.spotify.music','clear','launch com.spotify.music']],
  ['Websites','website','Try visiting x.com. Decide whether to stay or leave.','Does the website pause make sense here?', ['slow web:x.com','clear','launch com.android.chrome|x.com']],
  ['Notifications','quiet','Find the WhatsApp message waiting for you. Check when messages will arrive.','Would you trust this with important messages? Why?', ['quiet on','notify com.whatsapp|Ana|Are you coming on Friday?','clear','page Quiet']],
  ['Weekly report','week','Find what changed since last week. Decide what you would do differently.','What did the report tell you? What would make it more useful?', ['clear','page Today,Week']],
  ['Short videos',null,'YouTube opens freely here, but Shorts is limited. Tap Shorts at the bottom of YouTube and see what happens.','Did limiting only Shorts while keeping YouTube open feel clear?', ['unslow '+YT,'slow '+YT+'#short','clear','launch '+YT]],
  ['First-time setup',null,'Walk through the first-start setup guide: choose home apps, distracting apps, strictness, and simulated permissions.','Was anything confusing or too long during onboarding?', ['begin fresh']],
  ['Keep your own home screen',null,'LessPhone is running beside another launcher. Open Instagram from this home screen, or tap LessPhone to view your limits.','Would you use LessPhone alongside your current launcher? What felt missing?', ['begin beside']]
]
const currentTasks = () => still ? tasks.filter(t => t[1]) : tasks
const appVersion = typeof globalThis.lessphoneVersion === 'string' ? globalThis.lessphoneVersion : ''
const buildSha = typeof globalThis.lessphoneBuildSha === 'string' ? globalThis.lessphoneBuildSha : ''
const versionTag = appVersion ? (buildSha ? appVersion + ' (' + buildSha + ')' : appVersion) : buildSha
if (appVersion && $('buildLabel')) $('buildLabel').textContent = 'Design test · v' + appVersion
const MAX_TESTER_CHARS = 120
const MAX_NOTE_CHARS = 8000
const MAX_TOTAL_CHARS = 32000
const AUTOSAVE_MS = 1800
const sheet = $('sheet'), views = ['intro','review','notes','panel']
let index=0, active=0, topic='', still=false, custom='', entries={}, persistent=true
const key='lessphone-design-v1', idKey='lessphone-design-id-v1', tokenKey='lessphone-design-token-v1', nameKey='lessphone-design-name-v1', resetKey='lessphone-design-reset-v1'
let sessionId='', editToken='', testerName='', saveTimer=0, saveStatus='', saveIsError=false, syncing=false, pendingSubmit=null, sessionReset=false, retryUntil=0
try {
  const parsed=JSON.parse(localStorage.getItem(key)||'{}')
  entries=(parsed && typeof parsed==='object' && !Array.isArray(parsed))?parsed:{}
  sessionId=localStorage.getItem(idKey)||''
  editToken=localStorage.getItem(tokenKey)||''
  if(!sessionId || !editToken){
    sessionId=''
    editToken=''
    localStorage.removeItem(idKey)
    localStorage.removeItem(tokenKey)
  }
  testerName=localStorage.getItem(nameKey)||''
  sessionReset=localStorage.getItem(resetKey)==='1'
  if(sessionReset){
    sessionId=''
    editToken=''
    localStorage.removeItem(idKey)
    localStorage.removeItem(tokenKey)
    if(Object.keys(entries).length){
      saveStatus='Your previous feedback session was removed or expired. Tap “Save & submit feedback” to start a new submission.'
      saveIsError=true
    }else{
      sessionReset=false
      localStorage.removeItem(resetKey)
    }
  }
} catch {
  persistent=false
  entries={}
  sessionId=''
  editToken=''
  sessionReset=false
}
const display = id => {
  for (const view of views) $(view).hidden=view!==id
  if(!sheet.open) sheet.showModal()
  sheet.scrollTop=0
}
function ready(){
  if(still)return
  $('start').disabled=false
  $('start').textContent='Start testing'
}
const photo=document.createElement('img')
photo.hidden=true
$('body').append(photo)
function fallback(){
  if(now || still) return
  $('start').textContent='Live preview unavailable'
  const shotCount=tasks.filter(t=>t[1]).length
  $('intro').querySelector('p').textContent='This browser couldn’t start the simulation. You can still review '+shotCount+' screens and save your notes.'
}
setTimeout(fallback,25000)
function review(n){
  const items=currentTasks()
  index=Math.max(0,Math.min(n,items.length-1))
  const [name,,task,question,orders]=items[index]
  const isRunout=orders[0]==='runout'
  $('progress').textContent=(still?'Screen ':'Task ')+(index+1)+' of '+items.length
  $('subject').textContent=name
  $('mission').textContent=still?question:isRunout && !now.running && now.prompt!=='TimeUp'?'Choose a duration for Instagram, then tap the guide below the phone to end the session. Try closing Instagram.':task
  $('previousTask').disabled=!index
  $('nextTask').textContent=index===items.length-1?'Finish':'Next task'
  $('openTask').textContent=still?'View screenshot':'Try this task'
  $('features').hidden=still
  display('review')
}
function launchTask(){
  const items=currentTasks()
  active=index
  custom=''
  const [name,image,,,orders]=items[index]
  const isRunout=orders[0]==='runout'
  $('tasks').textContent=(index+1)+' / '+items.length+'  ·  '+name
  if(still){
    photo.src='screens/'+image+'.webp'
    photo.alt=name+' screenshot'
    photo.hidden=false
  }else if(isRunout && !now.running && now.prompt!=='TimeUp'){
    // A real session is needed for runout. Let the tester choose a duration first.
    const igTask=tasks.find(t=>t[0]==='Opening Instagram')
    run(igTask[4])
    $('tasks').textContent='Pick a time, then tap here'
    custom='End session'
  }else if(!isRunout || now.running) run(orders)
  sheet.close()
}
$('pictures').onclick=()=>{
  still=true
  active=0
  $('broken').hidden=true
  $('keys').hidden=true
  $('screen').style.visibility='hidden'
  review(0)
}
$('start').onclick=()=>review(0)
$('previousTask').onclick=()=>review(index-1)
$('nextTask').onclick=()=>index===currentTasks().length-1?notes('Overall'):review(index+1)
$('openTask').onclick=launchTask
$('tasks').onclick=()=>{
  if(custom==='End session' && now.running){index=active;launchTask();return}
  if(custom && custom!=='End session') display('panel')
  else if(now||still) review(active)
  else display('intro')
}
$('features').onclick=()=>display('panel')
$('close').onclick=()=>sheet.close()
sheet.addEventListener('click',e=>{
  if(e.target!==sheet) return
  const r=sheet.getBoundingClientRect()
  if(e.clientY<r.top || e.clientX<r.left || e.clientX>r.right) sheet.close()
})
function extra(name){
  custom=name
  $('tasks').textContent='Explore · '+name
  sheet.close()
}
$('all').addEventListener('click',e=>{
  if(e.target.dataset.f){
    const [i,j]=e.target.dataset.f.split(',')
    extra(all[i][1][j][0])
  }
})
$('sim').addEventListener('click',e=>{if(e.target.closest('[data-do]'))extra('Simulate')})
for(const id of ['next','prev','show']) $(id).addEventListener('click',()=>extra(steps[at].t))
for(const [id,title,action] of [['guide','Design tasks',()=>review(index)],['resume','Try on phone',()=>extra(steps[at].t)]]){
  const button=document.createElement('button')
  button.id=id
  button.textContent=title
  button.onclick=action
  if(id==='guide') $('panel').prepend(button)
  else $('tour').append(button)
}
const report=()=>{
  const base=versionTag?'LessPhone '+versionTag+' · Design test':'LessPhone · Design test'
  const head=testerName?base+' ('+testerName+')':base
  return [head,...Object.entries(entries).map(([name,value])=>name+'\n'+value)].join('\n\n')
}
function storeSession(id, token){
  sessionId=id||''
  editToken=token||''
  try{
    if(sessionId && editToken){
      localStorage.setItem(idKey,sessionId)
      localStorage.setItem(tokenKey,editToken)
    }else{
      localStorage.removeItem(idKey)
      localStorage.removeItem(tokenKey)
    }
  }catch{}
}
function setSessionReset(flag){
  sessionReset=Boolean(flag)
  try{
    if(sessionReset) localStorage.setItem(resetKey,'1')
    else localStorage.removeItem(resetKey)
  }catch{}
}
function totalEntryChars(){
  return Object.entries(entries).reduce((sum,[k,v])=>sum+k.length+v.length,0)
}
function validateDraft(){
  if(testerName.length>MAX_TESTER_CHARS) return 'Name is too long (max '+MAX_TESTER_CHARS+' characters).'
  for(const [k,v] of Object.entries(entries)){
    if(v.length>MAX_NOTE_CHARS) return 'Note for “'+k+'” is too long (max '+MAX_NOTE_CHARS.toLocaleString()+' characters).'
  }
  if(totalEntryChars()>MAX_TOTAL_CHARS) return 'All notes combined exceed the '+MAX_TOTAL_CHARS.toLocaleString()+'-character limit.'
  return ''
}
async function postFeedback(submitted){
  const payload={
    tester:testerName,
    entries,
    submitted,
    engine:still?'screenshots':(globalThis.lessphoneEngine||'unknown'),
    screen:window.innerWidth+'x'+window.innerHeight,
    appVersion,
    buildSha
  }
  if(sessionId && editToken){
    payload.id=sessionId
    payload.editToken=editToken
  }
  let res
  try{
    res=await fetch('/api/feedback',{
      method:'POST',
      headers:{'Content-Type':'application/json'},
      body:JSON.stringify(payload)
    })
  }catch{
    const err=new Error('network')
    err.kind='network'
    throw err
  }
  const data=await res.json().catch(()=>({}))
  if(!res.ok){
    const err=new Error(data.error||('HTTP '+res.status))
    err.kind='http'
    err.status=res.status
    err.serverError=typeof data.error==='string'?data.error:''
    err.retryAfter=Number(res.headers.get('Retry-After'))||0
    err.hadSession=Boolean(payload.id)
    throw err
  }
  if(data.id && data.editToken) storeSession(data.id,data.editToken)
}
function formatSyncError(err){
  if(err?.kind==='network'){
    return persistent
      ?'Offline—could not reach the beta server. Your notes stay in this browser; try again when online or use Copy all.'
      :'Offline—could not reach the beta server. Use Copy all to keep your notes.'
  }
  const status=err?.status||0
  const msg=err?.serverError||''
  if(status===403 && err?.hadSession){
    storeSession('','')
    setSessionReset(true)
    return 'Your previous feedback session was removed or expired. Tap “Save & submit feedback” to start a new submission.'
  }
  if(status===429){
    const wait=err.retryAfter>0?err.retryAfter:60
    retryUntil=Date.now()+wait*1000
    return 'Too many saves right now. Wait '+wait+'s and try again.'
  }
  if(status===400 || status===413){
    return (msg||'Your notes exceed the allowed length.')+' Shorten your notes and try again.'
  }
  if(status===507 || (status===503 && /full/i.test(msg))){
    return 'Beta feedback storage is full right now. Use Copy all to share your notes.'
  }
  if(status>=500){
    return 'The beta feedback server had an error (HTTP '+status+'). Your notes stay in this browser—try again later or use Copy all.'
  }
  return 'Could not save feedback (HTTP '+status+'). Try again or use Copy all.'
}
async function syncFeedback(submitted=false){
  if(!Object.keys(entries).length && !submitted) return
  if(sessionReset && !submitted) return
  const problem=validateDraft()
  if(problem){
    saveStatus=problem
    saveIsError=true
    refresh()
    return
  }
  const waitMs=retryUntil-Date.now()
  if(waitMs>0){
    const wait=Math.max(1,Math.ceil(waitMs/1000))
    saveStatus='Too many saves right now. Wait '+wait+'s and try again.'
    saveIsError=true
    if(!submitted) scheduleSave()
    refresh()
    return
  }
  if(syncing){
    pendingSubmit=Boolean(pendingSubmit || submitted)
    return
  }
  syncing=true
  saveStatus='Saving to beta server…'
  saveIsError=false
  refresh()
  try{
    await postFeedback(submitted)
    if(submitted) setSessionReset(false)
    saveStatus=submitted?'Feedback saved! Thanks for testing.':'Saved automatically to beta server.'
    saveIsError=false
  }catch(err){
    saveStatus=formatSyncError(err)
    saveIsError=true
  }finally{
    syncing=false
    refresh()
    if(pendingSubmit!==null){
      const next=pendingSubmit
      pendingSubmit=null
      if(retryUntil<=Date.now()) syncFeedback(next)
      else if(!next) scheduleSave()
    }
  }
}
function clearLocalDraft(){
  entries={}
  testerName=''
  setSessionReset(false)
  try{
    localStorage.removeItem(key)
    localStorage.removeItem(nameKey)
  }catch{}
  $('tester').value=''
  $('comment').value=''
}
async function deleteAllNotes(){
  if(syncing) return
  clearTimeout(saveTimer)
  saveTimer=0
  const hadServer=Boolean(sessionId && editToken)
  if(hadServer){
    const waitMs=retryUntil-Date.now()
    if(waitMs>0){
      const wait=Math.max(1,Math.ceil(waitMs/1000))
      saveStatus='Too many requests. Wait '+wait+'s before deleting.'
      saveIsError=true
      refresh()
      return
    }
    syncing=true
    saveStatus='Deleting your notes from the beta server…'
    saveIsError=false
    refresh()
    try{
      let res
      try{
        res=await fetch('/api/feedback/'+encodeURIComponent(sessionId),{
          method:'DELETE',
          headers:{'X-Edit-Token':editToken}
        })
      }catch{
        saveStatus='Offline—could not delete the server copy right now. Try again when online.'
        saveIsError=true
        return
      }
      if(!res.ok && res.status!==403){
        const data=await res.json().catch(()=>({}))
        if(res.status===429){
          const wait=Number(res.headers.get('Retry-After'))||60
          retryUntil=Date.now()+wait*1000
          saveStatus='Too many requests. Wait '+wait+'s before deleting.'
        }else{
          saveStatus=data.error||'Could not delete the server copy (HTTP '+res.status+'). Try again.'
        }
        saveIsError=true
        return
      }
      const unverified=res.status===403
      storeSession('','')
      clearLocalDraft()
      saveStatus=unverified
        ?'Local notes cleared, but server deletion could not be verified. Email support@lessphone.app if you need a server copy removed.'
        :'Your notes and beta server copy were deleted.'
      saveIsError=unverified
    }finally{
      syncing=false
      refresh()
    }
    return
  }
  clearLocalDraft()
  saveStatus='Local notes cleared.'
  saveIsError=false
  refresh()
}
function scheduleSave(){
  clearTimeout(saveTimer)
  if(sessionReset) return
  const delay=Math.max(AUTOSAVE_MS, retryUntil-Date.now())
  saveTimer=setTimeout(()=>{ saveTimer=0; syncFeedback(false) },delay)
}
function flushPendingDraft(){
  if(!saveTimer || syncing || sessionReset || retryUntil>Date.now()) return
  if(!Object.keys(entries).length || validateDraft()) return
  const payload={
    tester:testerName,
    engine:still?'screenshots':(globalThis.lessphoneEngine||'unknown'),
    screen:window.innerWidth+'x'+window.innerHeight,
    appVersion:appVersion,
    buildSha:buildSha,
    submitted:false,
    entries
  }
  if(sessionId && editToken){ payload.id=sessionId; payload.editToken=editToken }
  const body=JSON.stringify(payload)
  if(new Blob([body]).size>60000) return
  clearTimeout(saveTimer)
  saveTimer=0
  try{
    fetch('/api/feedback',{
      method:'POST',
      headers:{'Content-Type':'application/json'},
      body,
      keepalive:true
    }).then(res=>res.ok?res.json().catch(()=>null):null).then(data=>{
      if(data && data.id && data.editToken) storeSession(data.id,data.editToken)
      if(data){ saveStatus='Notes saved to the beta server.'; saveIsError=false; refresh() }
    }).catch(()=>{})
  }catch{}
}
addEventListener('pagehide',flushPendingDraft)
document.addEventListener('visibilitychange',()=>{
  if(document.hidden && saveTimer && !syncing && !sessionReset && retryUntil<=Date.now()){
    clearTimeout(saveTimer)
    saveTimer=0
    syncFeedback(false)
  }
})
function refresh(){
  const count=Object.keys(entries).length
  const noteLen=($('comment').value||'').length
  const total=totalEntryChars()
  const over=noteLen>MAX_NOTE_CHARS || total>MAX_TOTAL_CHARS
  if($('charCount')){
    $('charCount').textContent=noteLen.toLocaleString()+' / '+MAX_NOTE_CHARS.toLocaleString()
    $('charCount').className=over?'soft warn':'soft'
  }
  $('saved').textContent=saveStatus||(count?'Notes autosave to the beta server after you pause typing.':'Write a note—it will autosave to the beta server.')
  $('saved').className=saveIsError?'soft error':'soft'
  $('report').textContent=report()
  $('submit').disabled=$('share').disabled=$('copy').disabled=!count || over || syncing
  if($('clearNotes')) $('clearNotes').disabled=(!count && !testerName && !(sessionId && editToken)) || syncing
  $('note').textContent='Notes'+(count?' ('+count+')':'')
}
function notes(name){
  topic=name
  $('topic').textContent=name
  $('tester').value=testerName
  $('question').textContent=tasks.find(t=>t[0]===name)?.[3] || 'What worked well? What would you change first?'
  $('comment').value=entries[topic]||''
  refresh()
  display('notes')
}
$('feedback').onclick=()=>notes(currentTasks()[index][0])
$('note').onclick=()=>notes(custom && custom!=='End session'?custom:currentTasks()[active][0])
$('tester').oninput=e=>{
  testerName=e.target.value.trim()
  try{localStorage.setItem(nameKey,testerName)}catch{}
  if(Object.keys(entries).length && !sessionReset) scheduleSave()
  refresh()
}
$('comment').oninput=e=>{
  const value=e.target.value.trim()
  if(value) entries[topic]=value
  else delete entries[topic]
  try{localStorage.setItem(key,JSON.stringify(entries))}catch{persistent=false}
  const problem=validateDraft()
  if(problem){
    clearTimeout(saveTimer)
    saveStatus=problem
    saveIsError=true
  }else if(sessionReset){
    saveIsError=true
  }else if(Object.keys(entries).length){
    saveStatus='Unsaved changes…'
    saveIsError=false
    scheduleSave()
  }else{
    clearTimeout(saveTimer)
    saveStatus=sessionId && editToken
      ?'All note text cleared locally. Use “Clear & delete my notes” to delete the server copy too.'
      :''
    saveIsError=false
  }
  refresh()
}
$('submit').onclick=()=>syncFeedback(true)
if($('clearNotes')) $('clearNotes').onclick=()=>{
  if(confirm('Clear all your notes from this browser and delete the saved copy on the beta server?')){
    deleteAllNotes()
  }
}
$('copy').onclick=async()=>{
  try{
    await navigator.clipboard.writeText(report())
    saveStatus='Copied. Paste your notes into a message.'
    saveIsError=false
  }catch{
    $('report').parentElement.open=true
    saveStatus='Select and copy the notes below.'
    saveIsError=false
  }
  refresh()
}
$('share').onclick=async()=>{
  if(!navigator.share)return $('copy').click()
  try{await navigator.share({text:report()})}
  catch(e){
    if(e.name!=='AbortError'){
      saveStatus='Sharing unavailable. Try Copy all.'
      saveIsError=true
      refresh()
    }
  }
}
refresh()
display('intro')

/* Local-only WebView remote navigation. No network or global key interception. */
(function(){
  'use strict';
  var caps = {};
  try { caps=JSON.parse(window.Phone.deviceCapabilities()); } catch(e) { return; }
  window.DeviceCapabilities=caps;
  if(caps.tvEdition) {
    document.title='Vyperia Phone Cloner TV';
    var brand=document.querySelector('.brand strong'), creator=document.querySelector('#creatorCard h2');
    if(brand)brand.textContent='Phone Cloner TV';
    if(creator)creator.textContent='Vyperia Phone Cloner TV';
  }
  var body=document.body;
  if(caps.tv) body.classList.add('tv-mode');
  var css=document.createElement('style');
  css.textContent='.cap-hidden{display:none!important}.tv-mode .remote-focus{outline:3px solid #97c4ff!important;outline-offset:3px!important;box-shadow:0 0 0 6px rgba(73,147,255,.2)!important;scroll-margin-top:70px;scroll-margin-bottom:90px}';
  document.head.appendChild(css);
  function hide(selector){ var list=document.querySelectorAll(selector);for(var i=0;i<list.length;i++)list[i].classList.add('cap-hidden'); }
  if(!caps.camera) hide('[onclick="act(\'scan\')"]');
  if(!caps.bluetooth) {
    hide('#methodBt,#btHint,[onclick="act(\'bluetooth\')"],[onclick="act(\'discoverable\')"],[data-setting="bluetoothCompatibility"]');
  }
  if(!caps.directWifi) hide('#receiveDirectBtn,[onclick^="act(\'directJoin\'"]');
  if(!caps.contacts) {
    var contact=document.querySelector('[onclick="act(\'contacts\')"]');
    if(contact){var row=contact.closest('.choose');(row||contact).classList.add('cap-hidden');}
  }
  if(!caps.cloudPicker) {
    var cloud=document.querySelector('[onclick="act(\'cloud\')"]');
    if(cloud){var row=cloud.closest('.choose');(row||cloud).classList.add('cap-hidden');}
  }
  if(!caps.tv) return;
  var normal=document.getElementById('receiveBtn'), direct=document.getElementById('receiveDirectBtn');
  if(normal&&direct){normal.classList.remove('ghost');normal.classList.add('primary');direct.classList.remove('primary');direct.classList.add('ghost');
    if(normal.parentNode===direct.parentNode)normal.parentNode.insertBefore(normal,direct);}

  // QR is normally displayed by the TV and scanned using a phone. To SEND from
  // a TV, open its connection-code input automatically instead of requiring a camera.
  var connect=document.getElementById('connectCard');
  var details=document.getElementById('pasteDetails');
  var focused=null, pendingWasVisible=false, connectWasVisible=false;
  function visible(el){
    if(!el||!el.isConnected||el.disabled||el.closest('.hidden,.cap-hidden,[aria-hidden="true"]'))return false;
    var box=el.getBoundingClientRect();
    return box.width>0&&box.height>0&&getComputedStyle(el).visibility!=='hidden';
  }
  function candidates(root){
    var all=(root||document).querySelectorAll('button,input,textarea,select,summary,a[href],[tabindex="0"]');
    var out=[];
    for(var i=0;i<all.length;i++)if(visible(all[i]))out.push(all[i]);
    return out;
  }
  function focus(el){
    if(!visible(el))return;
    if(focused)focused.classList.remove('remote-focus');
    focused=el;
    el.classList.add('remote-focus');
    // Keep an actual DOM focus for accessibility on buttons. Text fields
    // are edited in a native Android dialog on OK, not via a forced TV cursor.
    var editing=el.tagName==='TEXTAREA'||(el.tagName==='INPUT'&&(el.type==='text'||el.type==='search'));
    if(editing){var active=document.activeElement;if(active&&active!==document.body)active.blur();}
    else{try{el.focus({preventScroll:true});}catch(e){el.focus();}}
    try{el.scrollIntoView({block:'nearest',inline:'nearest',behavior:'auto'});}catch(e){el.scrollIntoView(false);}
  }
  function initial(){
    return document.querySelector('.nav button.active')||candidates()[0];
  }
  function maintain(){
    var pending=document.getElementById('pendingCard'), p=visible(pending), c=visible(connect);
    if(p&&!pendingWasVisible){var first=candidates(pending)[0];if(first)focus(first);}
    pendingWasVisible=p;
    if(c&&!connectWasVisible&&!caps.camera&&details){details.open=true;var field=document.getElementById('pairCode');if(field)focus(field);}
    connectWasVisible=c;
    if(!visible(focused))focus(initial());
  }
  function activePane(){return document.querySelector('.pane.active');}
  function move(direction){
    maintain();
    if(!focused)return;
    var rect=focused.getBoundingClientRect(), x=(rect.left+rect.right)/2, y=(rect.top+rect.bottom)/2;
    var horizontal=direction==='left'||direction==='right', sign=direction==='left'||direction==='up'?-1:1;
    var onNav=!!focused.closest('.nav'), pane=activePane(), inPane=!!(pane&&pane.contains(focused));
    var all=candidates(), best=null, bestScore=Infinity;
    if(onNav){
      if(horizontal)all=candidates(focused.closest('.nav'));
      else if(direction==='up'&&pane){
        // Enter the active page before considering sticky brand controls. On TV
        // narrow right-aligned rows should remain reachable from any nav tab.
        var first=candidates(pane).filter(function(el){var b=el.getBoundingClientRect();return b.bottom>60&&b.top<window.innerHeight-78;})[0]||candidates(pane)[0];
        if(first){focus(first);return;}
      } else return;
    }
    if(inPane&&!horizontal){
      var page=candidates(pane).filter(function(el){if(el===focused)return false;var b=el.getBoundingClientRect();return sign*((b.top+b.bottom)/2-y)>2;});
      if(page.length)all=page;
    }
    for(var i=0;i<all.length;i++){
      var el=all[i];if(el===focused)continue;
      var b=el.getBoundingClientRect(),dx=(b.left+b.right)/2-x,dy=(b.top+b.bottom)/2-y;
      var along=sign*(horizontal?dx:dy),cross=Math.abs(horizontal?dy:dx);
      if(along<2)continue;
      // Preserve same-row/column preference before selecting a diagonal candidate.
      var overlap=horizontal?Math.min(rect.bottom,b.bottom)-Math.max(rect.top,b.top):Math.min(rect.right,b.right)-Math.max(rect.left,b.left);
      var cost=along+cross*(overlap>0?0.35:2.4)+(overlap>0?0:50);
      if(cost<bestScore){bestScore=cost;best=el;}
    }
    if(best)focus(best);
    else if(!horizontal)window.scrollBy(0,sign*Math.max(100,window.innerHeight*0.55));
  }
  function select(){
    maintain();if(!focused)return;
    var tag=focused.tagName, type=focused.type||'';
    if(tag==='TEXTAREA'||(tag==='INPUT'&&(type==='text'||type==='search'))){
      Phone.act('tvText',JSON.stringify({id:focused.id,value:focused.value,
          title:focused.getAttribute('aria-label')||focused.placeholder||'Edit'}));return;
    }
    if(tag==='SELECT'){
      var labels=[],values=[];
      for(var i=0;i<focused.options.length;i++){labels.push(focused.options[i].text);values.push(focused.options[i].value);}
      Phone.act('tvSelect',JSON.stringify({id:focused.id,labels:labels,values:values,
          selected:focused.selectedIndex,title:focused.getAttribute('aria-label')||'Choose'}));return;
    }
    var navTab=!!focused.closest('.nav');
    focused.click();
    setTimeout(function(){
      if(navTab){var p=activePane(), first=p&&candidates(p)[0];if(first)focus(first);}
      maintain();
    },60);
  }
  window.ClonerRemote={
    key:function(key){if(key==='select')select();else move(key);},
    value:function(id,value){
      var el=document.getElementById(id);if(!el)return;
      el.value=value;el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));focus(el);
    }
  };
  document.addEventListener('focusin',function(e){
    if(visible(e.target)&&e.target!==focused){
      if(focused)focused.classList.remove('remote-focus');
      focused=e.target;focused.classList.add('remote-focus');
    }
  });
  setInterval(maintain,450);
  setTimeout(maintain,50);
}());

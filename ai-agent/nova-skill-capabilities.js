/* Nova Skill Capabilities v1
 * ثلاث قدرات مستقلة: جرد التنفيذ الحقيقي، تركيب مهارة من أدوات موثوقة، واختبارها/تثبيتها.
 * لا يشغّل نص JavaScript مولّدًا ولا يستخدم eval أو Function. المهارة خطة بيانات محدودة،
 * والتنفيذ النهائي يمر عبر runTool وبوابات التطبيق الحالية.
 */
(function(root){
 'use strict';
 var SCHEMA=1,KEY='nova.skill.capabilities.v1',MAX_STEPS=20,MAX_BYTES=12000,NAME=/^[a-zA-Z][a-zA-Z0-9_-]{1,39}$/;
 function plain(o){return !!o&&typeof o==='object'&&!Array.isArray(o)&&Object.prototype.toString.call(o)==='[object Object]';}
 function jsonValue(v,depth){if(depth>12)return false;if(v===null||typeof v==='string'||typeof v==='boolean')return true;if(typeof v==='number')return isFinite(v);if(Array.isArray(v))return v.every(function(x){return jsonValue(x,depth+1);});if(!plain(v))return false;return Object.keys(v).every(function(k){return jsonValue(v[k],depth+1);});}
 function copy(v){try{return JSON.parse(JSON.stringify(v));}catch(e){return null;}}
 function size(s){return unescape(encodeURIComponent(String(s))).length;}
 function create(opts){
  var mem={},store=opts&&opts.store,verifiedTests=[];
  if(!store||typeof store.getItem!=='function'||typeof store.setItem!=='function')store={getItem:function(k){return mem[k]||null;},setItem:function(k,v){mem[k]=String(v);},removeItem:function(k){delete mem[k];}};
  function discover(source){
   var s=source||{},complete=Array.isArray(s.declarations)&&typeof s.hasHandler==='function'&&typeof s.bridgeStatus==='function',decls=Array.isArray(s.declarations)?s.declarations:[],has=typeof s.hasHandler==='function'?s.hasHandler:function(){return false;},bridge=typeof s.bridgeStatus==='function'?s.bridgeStatus:function(){return 'unknown';},tools=[],seen={};
   decls.forEach(function(d){var n=String(d&&d.name||'');if(!NAME.test(n)||seen[n])return;seen[n]=1;var h=false,b='not_required';try{h=has(n)===true;}catch(e){}try{b=String(bridge(n)||'unknown');}catch(e){b='error';}var required=b!=='not_required',ok=!required||b==='ready';tools.push({name:n,declared:true,handler:h,bridge:b,status:!h?'declaration_only':(!ok?'bridge_unavailable':'executable')});});
   return {schema:SCHEMA,complete:complete,total:tools.length,executable:tools.filter(function(t){return t.status==='executable';}).length,missingHandler:tools.filter(function(t){return !t.handler;}).map(function(t){return t.name;}),missingBridge:tools.filter(function(t){return t.handler&&t.status==='bridge_unavailable';}).map(function(t){return t.name;}),tools:tools};
  }
  function build(spec,inventory){
   var s=spec||{},name=String(s.name||'').trim(),desc=String(s.description||'').trim(),inv=inventory&&Array.isArray(inventory.tools)?inventory:null;
   if(!inv||inventory.complete!==true)return {ok:false,code:'inventory_incomplete'};
   if(!NAME.test(name))return {ok:false,code:'invalid_name'};
   if(!desc||desc.length>500)return {ok:false,code:'invalid_description'};
   if(!Array.isArray(s.steps)||!s.steps.length||s.steps.length>MAX_STEPS)return {ok:false,code:'invalid_steps'};
   var steps=[];
   for(var i=0;i<s.steps.length;i++){var st=s.steps[i];if(!plain(st)||!NAME.test(String(st.tool||'')))return {ok:false,code:'invalid_step',index:i};var cap=inv.tools.find(function(t){return t.name===st.tool;});if(!cap||cap.status!=='executable')return {ok:false,code:'tool_not_executable',tool:String(st.tool||''),index:i};var args=st.args==null?{}:st.args;if(!plain(args)||!jsonValue(args,0))return {ok:false,code:'invalid_args',index:i};var a=copy(args);if(!a)return {ok:false,code:'invalid_args',index:i};steps.push({tool:st.tool,args:a});}
   var skill={schema:SCHEMA,id:'skill_'+name,name:name,description:desc,steps:steps,createdAt:Number(s.now)||Date.now()};if(size(JSON.stringify(skill))>MAX_BYTES)return {ok:false,code:'too_large'};return {ok:true,skill:skill};
  }
  async function testSkill(skill,adapter){
   if(!skill||skill.schema!==SCHEMA||!Array.isArray(skill.steps))return {ok:false,code:'invalid_skill',passed:0,total:0};
   if(!adapter||typeof adapter.dryRun!=='function')return {ok:false,code:'test_adapter_missing',passed:0,total:skill.steps.length};
   var passed=0,results=[];for(var i=0;i<skill.steps.length;i++){try{var r=await adapter.dryRun(skill.steps[i].tool,copy(skill.steps[i].args),i),ok=!!(r&&r.ok===true);results.push({index:i,tool:skill.steps[i].tool,ok:ok,code:ok?'ok':String(r&&r.code||'test_failed')});if(!ok)return {ok:false,code:'step_test_failed',failedAt:i,passed:passed,total:skill.steps.length,results:results};passed++;}catch(e){results.push({index:i,tool:skill.steps[i].tool,ok:false,code:'test_exception'});return {ok:false,code:'step_test_exception',failedAt:i,passed:passed,total:skill.steps.length,results:results};}}
   var proof={ok:true,code:'all_steps_passed',passed:passed,total:skill.steps.length,results:results};verifiedTests.push({skill:JSON.stringify(skill),proof:proof});return proof;
  }
  async function install(skill,testResult,approval){
   if(approval!==true)return {ok:false,code:'approval_required'};
   if(!skill||skill.schema!==SCHEMA||!Array.isArray(skill.steps))return {ok:false,code:'invalid_skill'};
   var proofAt=verifiedTests.findIndex(function(x){return x.proof===testResult&&x.skill===JSON.stringify(skill);});if(proofAt<0||!testResult||testResult.ok!==true||testResult.passed!==skill.steps.length)return {ok:false,code:'test_required'};
   verifiedTests.splice(proofAt,1);var list=[];try{list=JSON.parse(store.getItem(KEY)||'[]');if(!Array.isArray(list))list=[];}catch(e){list=[];}
   if(list.some(function(x){return x&&x.id===skill.id;}))return {ok:false,code:'already_installed'};
   list.push(copy(skill));try{store.setItem(KEY,JSON.stringify(list));}catch(e){return {ok:false,code:'storage_failed'};}
   var check=[];try{check=JSON.parse(store.getItem(KEY)||'[]');}catch(e){}var found=Array.isArray(check)&&check.find(function(x){return x&&x.id===skill.id;});
   if(!found||JSON.stringify(found)!==JSON.stringify(skill))return {ok:false,code:'readback_mismatch'};return {ok:true,code:'installed_verified',id:skill.id};
  }
  async function execute(skill,runtime){
   if(!skill||skill.schema!==SCHEMA||!Array.isArray(skill.steps))return {ok:false,code:'invalid_skill',completed:0};
   if(!list().some(function(x){return x&&x.id===skill.id&&JSON.stringify(x)===JSON.stringify(skill);}))return {ok:false,code:'not_installed',completed:0};
   if(!runtime||typeof runtime.runTool!=='function')return {ok:false,code:'runtime_missing',completed:0};
   var done=0,results=[];for(var i=0;i<skill.steps.length;i++){var st=skill.steps[i];if(typeof runtime.authorize==='function'){var allowed=false;try{allowed=await runtime.authorize(st.tool,st.args,i)===true;}catch(e){}if(!allowed)return {ok:false,code:'authorization_denied',completed:done,results:results};}
    try{var r=await runtime.runTool(st.tool,copy(st.args),i);if(!r||r.ok!==true)return {ok:false,code:'step_failed',failedAt:i,completed:done,results:results};done++;results.push({tool:st.tool,ok:true});}catch(e){return {ok:false,code:'step_exception',failedAt:i,completed:done,results:results};}}
   return {ok:true,code:'completed',completed:done,total:skill.steps.length,results:results};
  }
  function list(){try{var a=JSON.parse(store.getItem(KEY)||'[]');return Array.isArray(a)?a:[];}catch(e){return [];}}
  return Object.freeze({discover:discover,build:build,test:testSkill,install:install,execute:execute,list:list,SCHEMA:SCHEMA,KEY:KEY});
 }
 var api=create();root.NovaSkillCapabilities=Object.freeze({discover:api.discover,build:api.build,test:api.test,install:api.install,execute:api.execute,list:api.list,SCHEMA:api.SCHEMA,KEY:api.KEY,create:create});
})(typeof window!=='undefined'?window:globalThis);

import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {execFileSync} from 'node:child_process';
import {chromium} from 'playwright-core';
import {stringify,parse} from 'devalue';
const read=p=>readFile(new URL(p,import.meta.url),'utf8');
const root='../../app/src/test/resources/';
const runtime=await read(root+'extensions/shared/runtime.js');
const extension=await read(root+'extensions/extensions/moviebox/extension.js');
const compat=await read('../../app/src/main/assets/source-compat/moviebox-1.2.0.js');
const observer=await read('../../app/src/main/assets/scrape/stream-observer.js');
const home=JSON.parse(await read(root+'moviebox/home.json'));
const detailHtml=await read(root+'moviebox/steps-detail.html');
const raw=detailHtml.match(/<script[^>]*>([\s\S]*?)<\/script>/)[1];
const captured=parse(raw);
const detail=Object.values(captured.data).find(v=>v?.data?.subject).data;
const b=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||'/usr/bin/chromium',headless:true,args:['--no-sandbox']});
try {
  const p=await b.newPage();let pageData=detail;const requests=[];
  await p.route('https://runtime.test/**',async route=>{
    if(route.request().method()!=='POST')return route.fulfill({body:'<html></html>',contentType:'text/html'});
    const request=JSON.parse(route.request().postData());requests.push(request);
    const url=new URL(request.url);let body;
    if(url.pathname.endsWith('/home'))body=JSON.stringify(home);
    else if(url.pathname.includes('/moviedetail/'))body='<script id="__NUXT_DATA__" type="application/json">'+stringify({data:{detail:{data:pageData}},once:new Set()})+'</script>';
    else if(url.pathname.endsWith('/subject/play'))body=JSON.stringify({code:0,data:{streams:[{url:'https://cdn.test/full-movie.mp4?token=abc',format:'mp4',signCookie:'signed=value'}],captions:[{url:'https://cdn.test/id.vtt',lanName:'Indonesia',lan:'id'}]}});
    else throw Error('Unexpected fixture '+request.url);
    return route.fulfill({contentType:'application/json',body:JSON.stringify({status:200,url:request.url,body})});
  });
  await p.goto('https://runtime.test/');
  await p.evaluate(()=>{window.MovieSourceHttp={request(raw){const x=new XMLHttpRequest();x.open('POST','/bridge',false);x.send(raw);return x.responseText}};window.fetch=undefined;});
  await p.evaluate(runtime+'\n'+extension+'\n'+compat);
  const call=(method,args)=>p.evaluate(async({method,args})=>{try{return await MovieSources.moviebox[method](args)}catch(e){return {ok:false,error:{code:e.code,message:e.message}}}},{method,args});
  const h=await call('home');assert.equal(h.ok,true);assert(h.data.shelves.some(s=>s.title==='Epic Fantasy'));assert(h.data.shelves.some(s=>s.title==='Free Now!'));
  const url='https://movieboxhd.net/moviedetail/'+detail.subject.detailPath+'?id='+detail.subject.subjectId;
  const d=await call('detail',{url});assert.equal(d.ok,true,JSON.stringify(d));assert.equal(d.data.title,'Steps');assert.deepEqual(d.data.seasons,[]);assert(d.data.cast.includes('Ali Wong'));assert.equal(d.data.durationText,'1h 42m');
  const blocked=await call('stream',{url});assert.equal(blocked.error.code,'ACCESS_BLOCKED');assert(!requests.some(r=>r.url.includes('/subject/play')));
  // Synthetic unrestricted counterpart isolates the old truthy-object guard;
  // this is not a claim that the captured film is publicly playable.
  pageData={...detail,adUnlockRequired:false,accessStrategy:{ruleType:0,requiredVipLevel:0},subject:{...detail.subject,accessStrategy:{ruleType:0,requiredVipLevel:0}}};
  const stream=await call('stream',{url});assert.equal(stream.ok,true,JSON.stringify(stream));assert.equal(stream.data.media[0].headers.Cookie,'signed=value');assert.equal(stream.data.media[0].headers.Referer,url);assert.equal(stream.data.subtitles[0].language,'id');
  assert(!stream.data.media.some(s=>s.url===detail.subject.trailer?.videoAddress?.url));
  await call('home');
  const movieAlias=await call('stream',{url:'moviebox:'+detail.subject.subjectId+':s1:e1'});assert.equal(movieAlias.ok,true);
  const movieQuery=new URL(requests.filter(r=>r.url.includes('/subject/play')).at(-1).url).searchParams;assert.equal(movieQuery.get('se'),'0');assert.equal(movieQuery.get('ep'),'0');
  pageData={...pageData,subject:{...pageData.subject,subjectType:2,duration:0},resource:{seasons:[{se:2,maxEp:3,allEp:'1,3'}]}};
  const tv=await call('detail',{url});assert.equal(tv.data.durationText,null);assert.deepEqual(tv.data.seasons[0].episodes.map(e=>e.number),[1,3]);
  const episodes=await call('episodes',{url});assert.equal(episodes.schema,'freepi.episodes.v1');assert.equal(episodes.data.seasons[0].number,2);
  const episodeUrl='moviebox:'+detail.subject.subjectId+':s2:e3';
  await call('home'); // Exercise the source's persisted detail-path lookup.
  const episode=await call('stream',{url:episodeUrl});assert.equal(episode.ok,true,JSON.stringify(episode));
  const query=new URL(requests.filter(r=>r.url.includes('/subject/play')).at(-1).url).searchParams;assert.equal(query.get('se'),'2');assert.equal(query.get('ep'),'3');
  console.log('MovieBox repairs: captured home/detail, cast, movie/series identity, unlock restrictions, canonical episodes, signed headers and subtitles passed');
  await p.close();

  const c=await b.newContext();const events=[];let verifyRequests=0,postRequests=0;
  await c.exposeBinding('record',(_,name,args)=>events.push({name,args}));
  await c.addInitScript({content:`window.FreepiScrapeBridge={};['playerPage','playerState','postMessage','metadataResponse'].forEach(function(name){window.FreepiScrapeBridge[name]=function(){window.record(name,Array.from(arguments));};});window.__freepiRequestId='fixture-request';window.__freepiRequestUrl='https://node.test/iframe3/hydrax/test-id';window.__freepiProviderUrl='https://provider.test/embed';window.__freepiMaxDepth=6;window.__freepiDeadline=Date.now()+10000;\n${observer}`});
  await c.route('https://**/*',route=>{
    const u=new URL(route.request().url());
    if(u.hostname==='catalog.test')return route.fulfill({contentType:'text/html',body:`<iframe id="main-player" src="https://node.test/default"></iframe><a data-server="hydrax" data-url="https://node.test/iframe3/hydrax/test-id" href="https://node.test/iframe3/hydrax/test-id">Hydrax</a><iframe src="https://ad.test/"></iframe><script>document.querySelector('a').onclick=function(e){e.preventDefault();document.querySelector('#main-player').src=this.dataset.url+'?v=1'}</script>`});
    if(u.hostname==='ad.test')return route.fulfill({contentType:'text/html',body:'<video src="https://cdn.test/advert.mp4"></video>'});
    if(u.pathname==='/api.php'){postRequests++;assert.equal(route.request().postData(),'host=hydrax&id=test-id');return route.fulfill({contentType:'application/json',body:'{"embedUrl":"https://provider.test/embed"}'});}
    if(u.pathname==='/default')return route.fulfill({contentType:'text/html',body:'<html>Default provider</html>'});
    if(u.hostname==='node.test')return route.fulfill({contentType:'text/html',body:`<iframe id="video-iframe"></iframe><script>var x=new XMLHttpRequest();x.open('POST','/api.php');x.onload=function(){document.querySelector('iframe').src=JSON.parse(x.responseText).embedUrl};x.send('host=hydrax&id=test-id')</script>`});
    if(u.pathname==='/embed')return route.fulfill({contentType:'text/html',body:`<script>fetch('/verify/once').then(r=>r.json()).then(v=>window.playerMetadata=v)</script><div id="player"></div>`});
    if(u.pathname==='/verify/once'){verifyRequests++;return route.fulfill({contentType:'application/json',body:'{"status":"success","fileUrl":"https://cdn.test/manifest?token=abc","tracks":[{"file":"https://cdn.test/id.vtt","language":"id"}]}'});}
    return route.fulfill({status:404,body:''});
  });
  const page=await c.newPage();await page.goto('https://catalog.test/');
  for(let i=0;i<35&&!events.some(e=>e.name==='postMessage');i++)await page.waitForTimeout(100);
  const metadata=events.filter(e=>e.name==='postMessage').map(e=>JSON.parse(e.args[1]));assert(metadata.length>0,'Observer did not deliver metadata');
  const payload=metadata.find(m=>m.data.media.some(s=>s.url==='https://cdn.test/manifest?token=abc'));assert(payload,'Extensionless verify metadata missing');assert.equal(payload.data.pageUrl,'https://provider.test/embed');assert.equal(payload.data.depth,2);assert.equal(payload.data.subtitles[0].language,'id');
  assert.equal(verifyRequests,1,'Verify must never be replayed');assert.equal(postRequests,1);assert(!events.some(e=>e.name==='playerPage'&&e.args[1]==='https://ad.test/'));assert(!metadata.some(m=>m.data.media.some(s=>s.url.includes('advert'))));
  console.log('Hydrax browser observer: cross-origin frame ancestry, real XHR handshake/fetch response, extensionless metadata, no verify replay and ad-frame isolation passed (synthetic network)');
  await c.close();
  if (process.argv.includes('--live')) {
    const livePage=await b.newPage();
    await livePage.route('https://runtime.test/**',route=>{
      if(route.request().method()!=='POST')return route.fulfill({contentType:'text/html',body:'<html></html>'});
      const req=JSON.parse(route.request().postData());
      const args=['--fail-with-body','--silent','--show-error','--location','--max-time','25','--write-out','\\nHTTP_STATUS:%{http_code}',req.url,'--request',req.method||'GET'];
      for(const [key,value]of Object.entries(req.headers||{}))args.push('--header',key+': '+value);
      if(req.body)args.push('--data-binary',req.body);
      let output;try{output=execFileSync('curl',args,{encoding:'utf8',maxBuffer:8*1024*1024});}catch(e){output=String(e.stdout||'');}
      const separator='\nHTTP_STATUS:';
      const at=output.lastIndexOf(separator);
      return route.fulfill({contentType:'application/json',body:JSON.stringify({status:Number(output.slice(at+separator.length)),url:req.url,body:output.slice(0,at)})});
    });
    await livePage.goto('https://runtime.test/');
    await livePage.evaluate(()=>{window.MovieSourceHttp={request(raw){const x=new XMLHttpRequest();x.open('POST','/bridge',false);x.send(raw);return x.responseText}};window.fetch=undefined;});
    await livePage.evaluate(runtime+'\n'+extension+'\n'+compat);
    const result=await livePage.evaluate(async()=>{
      const source=MovieSources.moviebox,home=await source.home();
      const card=home.data.shelves.find(s=>s.title==='Popular Movie').items[0];
      const detail=await source.detail({url:card.url});
      let stream;try{const value=await source.stream({url:card.url});stream={ok:value.ok,candidates:value.data.media.length};}catch(e){stream={ok:false,code:e.code,message:e.message};}
      return {home:{ok:home.ok,shelves:home.data.shelves.filter(s=>s.items.length).length},detail:{ok:detail.ok,title:detail.data.title,cast:detail.data.cast.length,seasons:detail.data.seasons.length},stream};
    });
    assert(result.home.ok&&result.detail.ok);assert(result.detail.cast>0);
    console.log('LIVE repaired MovieBox module (candidate count does not establish playback):',JSON.stringify(result));
    await livePage.close();
  }
} finally {await b.close();}

/* Live Chromium/CDP inspection. Captures are diagnostics, not playback tests.
 * Outputs stay in the ignored artifacts directory. No CAPTCHA/ad/unlock automation. */
import {chromium} from 'playwright-core';
import {mkdir,writeFile} from 'node:fs/promises';
const out=new URL('./artifacts/',import.meta.url);await mkdir(out,{recursive:true});
const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||'/usr/bin/chromium',headless:true,args:['--no-sandbox']});
const context=await browser.newContext();
const reports=[];
function safeUrl(raw){try{const u=new URL(raw);for(const key of [...u.searchParams.keys()])if(/token|sign|auth|key|policy/i.test(key))u.searchParams.set(key,'[REDACTED]');return u.href}catch{return raw}}
function headers(raw){return Object.fromEntries(Object.entries(raw||{}).map(([key,value])=>[key,/authorization|cookie|token|signature|api-key|x-user/i.test(key)?'[REDACTED]':value]));}
async function inspect(name,url,{selectMovie=false,watch=false,hydrax=false}={}){
 const page=await context.newPage();const cdp=await context.newCDPSession(page);const network=new Map(),tasks=[];
 await cdp.send('Network.enable');
 cdp.on('Network.requestWillBeSent',event=>{
   if(!['Document','XHR','Fetch','Media'].includes(event.type))return;
   network.set(event.requestId,{url:safeUrl(event.request.url),method:event.request.method,headers:headers(event.request.headers),postData:event.request.postData,resourceType:event.type,initiator:event.initiator.type});
 });
 cdp.on('Network.responseReceived',event=>{const row=network.get(event.requestId);if(row)Object.assign(row,{status:event.response.status,mimeType:event.response.mimeType,responseHeaders:headers(event.response.headers)});});
 cdp.on('Network.loadingFinished',event=>{
   const row=network.get(event.requestId);if(!row||!/json|html/.test(row.mimeType||'')||event.encodedDataLength>2*1024*1024)return;
   tasks.push(cdp.send('Network.getResponseBody',{requestId:event.requestId}).then(r=>{if(!r.base64Encoded&&r.body.length<=2*1024*1024)row.responseBody=r.body;}).catch(()=>{}));
 });
 cdp.on('Network.loadingFailed',event=>{const row=network.get(event.requestId);if(row)row.error=event.errorText;});
 const report={name,requestedUrl:url,startedAt:new Date().toISOString()};
 try{
   const response=await page.goto(url,{waitUntil:'domcontentloaded',timeout:30000});await page.waitForTimeout(3500);
   report.status=response.status();report.finalUrl=page.url();report.title=await page.title();
   report.blocked=/just a moment|attention required/i.test(report.title)||[401,403,429,451].includes(report.status);
   if(selectMovie&&!report.blocked){report.selectedMovie=await page.locator('a[href*="/moviedetail/"]').evaluateAll(as=>{const a=as.find(a=>a.href.includes('home_Popular+Movie'));return a?{title:a.textContent.trim(),url:a.href}:null;});}
   if(hydrax&&!report.blocked){const control=page.locator('a[data-server="hydrax"][data-url]').first();if(await control.count()){report.selectedHydrax=await control.getAttribute('data-url');await control.click();await page.waitForTimeout(5000);}}
   if(watch&&!report.blocked){const button=page.getByRole('button',{name:'Watch Online',exact:true});if(await button.count()){await button.click();await page.waitForTimeout(5000);}}
   report.structure=await page.evaluate(()=>({headings:[...document.querySelectorAll('h1,h2,h3')].map(e=>e.textContent.trim()).slice(0,40),nuxtBytes:document.querySelector('#__NUXT_DATA__')?.textContent.length||0,frames:[...document.querySelectorAll('iframe[src]')].map(f=>f.src),videos:[...document.querySelectorAll('video')].map(v=>({src:v.currentSrc,duration:Number.isFinite(v.duration)?v.duration:null}))}));
   await writeFile(new URL(name+'.html',out),await page.content());await page.screenshot({path:new URL(name+'.png',out).pathname,fullPage:false});
 }catch(e){report.error=e.message;}
 await Promise.allSettled(tasks);report.network=[...network.values()];
 await writeFile(new URL(name+'-network.json',out),JSON.stringify(report,null,2));reports.push(report);
 console.log(JSON.stringify({name,status:report.status,title:report.title,blocked:report.blocked,error:report.error,requests:report.network.length,selectedMovie:report.selectedMovie}));
 await page.close();return report;
}
try{
 const lk=await inspect('lk21','https://tv13.lk21official.cc/');
 if(lk.blocked)for(const [i,url]of['https://tv.lk21online.de/','https://tv.lk21official.cc/','https://tv6.lk21.am.in/'].entries())await inspect('lk21-mirror-'+i,url);
 // A detail URL can be supplied after discovery. Do not invent a provider ID.
 const lkDetail=process.env.LK21_DETAIL_URL;if(lkDetail)await inspect('lk21-detail',lkDetail,{hydrax:true});
 const moviebox=await inspect('moviebox-home','https://moviebox.ph/',{selectMovie:true});
 if(moviebox.selectedMovie)await inspect('moviebox-detail',moviebox.selectedMovie.url,{watch:true});
 const summary=reports.map(({network,structure,...r})=>({...r,structure,network:network.filter(n=>/subject\/play|\/api.php|\/verify\/|\/home\?/.test(n.url)).map(({responseBody,headers,responseHeaders,...n})=>n)}));
 await writeFile(new URL('summary.json',out),JSON.stringify(summary,null,2));
}finally{await browser.close();}

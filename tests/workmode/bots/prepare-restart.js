const mineflayer=require('mineflayer'),fs=require('fs'),path=require('path');
const root=path.join(__dirname,'..','server');const fd=fs.openSync(path.join(root,'control.pipe'),'w');
const cmd=s=>{console.log('SERVER_COMMAND',s);fs.writeSync(fd,s+'\n')};const wait=ms=>new Promise(r=>setTimeout(r,ms));
const bot=mineflayer.createBot({host:'127.0.0.1',port:25578,username:'FlowerTestA',auth:'offline',version:'1.21.1'});
bot.on('error',e=>console.log('ERROR',e.message));bot.on('kicked',e=>console.log('KICKED',JSON.stringify(e)));
bot.once('spawn',async()=>{try{cmd('deop FlowerTestB');cmd('tp FlowerTestA 1.5 121 1.5');await wait(2500);const v=Buffer.from('share|0|121|0|true');bot._client.write('custom_payload',{channel:'flowerstone:action',data:Buffer.concat([Buffer.from([v.length]),v])});await wait(2000);console.log('RESTART_FIXTURE_READY');bot.quit();fs.closeSync(fd);process.exit(0)}catch(e){console.error(e);process.exit(1)}});
setTimeout(()=>{console.log('FIXTURE_TIMEOUT');process.exit(1)},45000).unref();

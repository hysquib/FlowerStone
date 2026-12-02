const mineflayer=require('mineflayer'),fs=require('fs'),path=require('path');
const root=path.join(__dirname,'..','server'),fd=fs.openSync(path.join(root,'control.pipe'),'w');
const cmd=s=>{console.log('SERVER_COMMAND',s);fs.writeSync(fd,s+'\n')};const wait=ms=>new Promise(r=>setTimeout(r,ms));
const bot=mineflayer.createBot({host:'127.0.0.1',port:25578,username:'FlowerTestA',auth:'offline',version:'1.21.1'});
bot.on('error',e=>console.log('ERROR',e.message));bot.on('kicked',e=>console.log('KICKED',JSON.stringify(e)));
bot._client.on('craft_recipe_response',p=>console.log('CRAFT_RESPONSE',JSON.stringify(p)));
bot.once('spawn',async()=>{try{
  cmd('forceload add 0 0');await wait(8000);
  cmd('gamemode survival FlowerTestA');cmd('clear FlowerTestA');cmd('setblock 4 120 0 minecraft:crafting_table');cmd('tp FlowerTestA 4.5 120 2.5');
  cmd('give FlowerTestA minecraft:cobblestone 4');cmd('give FlowerTestA minecraft:redstone 1');cmd('recipe give FlowerTestA flowerstone:magic_stone');await wait(3500);
  bot._client.write('block_place',{hand:0,location:{x:4,y:120,z:0},direction:1,cursorX:.5,cursorY:1,cursorZ:.5,insideBlock:false,sequence:40});await wait(2500);
  if(!bot.currentWindow)throw Error('crafting window did not open');console.log('WINDOW',bot.currentWindow.id,bot.currentWindow.type);
  bot._client.write('craft_recipe_request',{windowId:bot.currentWindow.id,recipe:'flowerstone:magic_stone',makeAll:false});await wait(2500);
  console.log('CRAFTING_SLOTS',JSON.stringify(bot.currentWindow.slots.slice(0,10).map(x=>x&&{type:x.type,name:x.name,count:x.count})));
  await bot.clickWindow(0,0,1);await wait(2000);
  console.log('INVENTORY_AFTER_CRAFT',JSON.stringify(bot.inventory.items().map(x=>({type:x.type,name:x.name,count:x.count,slot:x.slot}))));
  cmd('execute if items entity FlowerTestA inventory.* flowerstone:magic_stone run say FLOWERSTONE_CRAFT_VERIFIED');await wait(2500);
  cmd('execute if items entity FlowerTestA hotbar.* flowerstone:magic_stone run say FLOWERSTONE_CRAFT_VERIFIED');await wait(2500);
  const log=fs.readFileSync(path.join(root,'../server.log'),'utf8');if(!/\[Server\] FLOWERSTONE_CRAFT_VERIFIED/.test(log))throw Error('server did not confirm crafted item in inventory');
  console.log('SURVIVAL_CRAFT_PASS');bot.quit();fs.closeSync(fd);process.exit(0)
}catch(e){console.error('SURVIVAL_CRAFT_FAILED',e.stack);try{bot.quit();fs.closeSync(fd)}catch{}process.exit(1)}});
setTimeout(()=>{console.error('CRAFT_TEST_TIMEOUT');process.exit(1)},90000).unref();

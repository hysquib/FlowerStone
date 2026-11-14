const mineflayer = require('mineflayer');
const fs = require('fs');
const path = require('path');
const root = path.join(__dirname, '..', 'server');
const fd = fs.openSync(path.join(root, 'control.pipe'), 'w');
const cmd = command => { console.log('SERVER_COMMAND', command); fs.writeSync(fd, command + '\n'); };
const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
const make = name => new Promise((resolve, reject) => {
  const bot = mineflayer.createBot({ host:'127.0.0.1', port:25578, username:name, auth:'offline', version:'1.21.1' });
  bot.once('spawn', () => { console.log(name, 'SPAWN'); resolve(bot); });
  bot.on('error', e => console.log(name, 'ERROR', e.message));
  bot.on('kicked', e => { console.log(name, 'KICKED', JSON.stringify(e)); reject(new Error('kicked')); });
  bot._client.on('custom_payload', packet => { if (packet.channel.startsWith('flowerstone:')) console.log(name, 'MOD_PAYLOAD', packet.channel, packet.data.length); });
});
function records() {
  const buf = fs.readFileSync(path.join(root, 'world', 'data', 'flowerstone.dat')); let p=0;
  const int = () => {const n=buf.readInt32BE(p);p+=4;return n};
  const str = () => {const n=buf.readUInt16BE(p);p+=2;const x=buf.subarray(p,p+n).toString('utf8');p+=n;return x};
  if(int() !== 0x464c5354 || int() !== 1) throw Error('unexpected data format');
  const stones=[]; for(let i=0,n=int();i<n;i++){const id=str(),owner=str(),name=str(),dimension=str(),x=int(),y=int(),z=int(),shared=!!buf[p++];stones.push({id,owner,name,dimension,x,y,z,shared})}
  const players={};for(let i=0,n=int();i<n;i++){const player=str(),count=int();players[player]=[];for(let j=0;j<count;j++)players[player].push(str())}
  return {stones,players};
}
function place(bot,x,y,z) { bot._client.write('block_place',{hand:0,location:{x,y,z},direction:1,cursorX:0.5,cursorY:1,cursorZ:0.5,insideBlock:false,sequence:1}); }
function use(bot,x,y,z) { bot._client.write('block_place',{hand:0,location:{x,y,z},direction:1,cursorX:0.5,cursorY:1,cursorZ:0.5,insideBlock:false,sequence:2}); }
function custom(bot,value) {const raw=Buffer.from(value,'utf8'); if(raw.length>=128)throw Error('packet too long');bot._client.write('custom_payload',{channel:'flowerstone:action',data:Buffer.concat([Buffer.from([raw.length]),raw])});}
function check(value,label){if(!value)throw Error(label);console.log('PASS',label)}
async function main(){
  const [a,b]=await Promise.all([make('FlowerTestA'),make('FlowerTestB')]);
  cmd('forceload add 0 0'); await wait(12000);
  cmd('fill -2 119 -2 12 119 5 minecraft:stone');
  cmd('setblock 0 120 0 minecraft:stone');
  cmd('setblock 8 120 0 minecraft:stone');
  cmd('tp FlowerTestA 0.5 120 2.5');cmd('tp FlowerTestB 1.5 120 2.5');
  cmd('item replace entity FlowerTestA weapon.mainhand with flowerstone:magic_stone 2');
  await wait(3000); place(a,0,120,0); await wait(3000);
  let state=records();console.log('REGISTRY_AFTER_PLACE',JSON.stringify(state));
  const first=state.stones.find(s=>s.x===0&&s.y===121&&s.z===0);
  check(!!first,'player placement registers first stone');
  check(first.owner===a.player.uuid,'placing player becomes owner');
  cmd('tp FlowerTestA 8.5 120 2.5');await wait(2500);place(a,8,120,0);await wait(2500);
  state=records();const second=state.stones.find(s=>s.x===8&&s.y===121&&s.z===0);
  check(!!second && second.owner===a.player.uuid,'player placement registers second stone');
  cmd('tp FlowerTestB 1.5 121 1.5');await wait(2000);use(b,0,121,0);await wait(2500);
  state=records();check((state.players[b.player.uuid]||[]).includes(first.id),'visitor activation persists');
  cmd('tp FlowerTestA 1.5 121 1.5');await wait(2000);
  custom(b,'share|0|121|0|true');await wait(1500);state=records();check(!state.stones.find(s=>s.id===first.id).shared,'visitor cannot enable sharing');
  custom(a,'share|0|121|0|true');await wait(1500);state=records();check(state.stones.find(s=>s.id===first.id).shared,'owner enables sharing');
  custom(a,'travel|0|121|0|'+second.id);await wait(3000);
  console.log('PLAYER_A_POSITION',JSON.stringify(a.entity.position));
  check(Math.abs(a.entity.position.x-8.5)<1 && Math.abs(a.entity.position.z-0.5)<1,'owner travels between activated stones');
  console.log('STONE_FLOW_PASS');a.quit();b.quit();fs.closeSync(fd);process.exit(0);
}
main().catch(e=>{console.error('STONE_FLOW_FAILED',e.stack);try{fs.closeSync(fd)}catch{}process.exit(1)});
setTimeout(()=>{console.error('STONE_FLOW_TIMEOUT');process.exit(1)},150000).unref();

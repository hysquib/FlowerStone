const mineflayer = require('mineflayer');
const fs = require('fs');
const path = require('path');
const root = path.join(__dirname, '..', 'server');
const fd = fs.openSync(path.join(root, 'control.pipe'), 'w');
const cmd = s => {console.log('SERVER_COMMAND',s);fs.writeSync(fd,s+'\n')};
const wait=ms=>new Promise(r=>setTimeout(r,ms));
let received=[];
const make=name=>new Promise((resolve,reject)=>{
  const b=mineflayer.createBot({host:'127.0.0.1',port:25578,username:name,auth:'offline',version:'1.21.1'});
  b.once('spawn',()=>{console.log(name,'SPAWN');resolve(b)});
  b.on('error',e=>console.log(name,'ERROR',e.message));
  b.on('kicked',e=>{console.log(name,'KICKED',JSON.stringify(e));reject(Error('kicked'))});
  b._client.on('custom_payload',p=>{if(p.channel==='flowerstone:menu'){let n=0,shift=0,i=0;do{let c=p.data[i++];n|=(c&127)<<shift;shift+=7;if(!(c&128))break}while(i<5);try{const v=JSON.parse(p.data.subarray(i,i+n).toString('utf8'));received.push(v);console.log(name,'MENU',JSON.stringify(v))}catch(e){console.log('MENU_PARSE_ERROR',e.message)}}});
});
function records(){const b=fs.readFileSync(path.join(root,'world/data/flowerstone.dat'));let p=0;const i=()=>{let x=b.readInt32BE(p);p+=4;return x};const s=()=>{let n=b.readUInt16BE(p);p+=2;let x=b.subarray(p,p+n).toString('utf8');p+=n;return x};if(i()!==0x464c5354||i()!==1)throw Error('bad registry');let stones=[];for(let n=i();n;n--){let id=s(),owner=s(),name=s(),dimension=s(),x=i(),y=i(),z=i(),shared=!!b[p++];stones.push({id,owner,name,dimension,x,y,z,shared})}let players={};for(let n=i();n;n--){let u=s(),count=i();players[u]=[];for(let j=0;j<count;j++)players[u].push(s())}return{stones,players}}
function custom(bot,s){const b=Buffer.from(s,'utf8');bot._client.write('custom_payload',{channel:'flowerstone:action',data:Buffer.concat([Buffer.from([b.length]),b])})}
function use(bot,x,y,z){bot._client.write('block_place',{hand:0,location:{x,y,z},direction:1,cursorX:0.5,cursorY:1,cursorZ:0.5,insideBlock:false,sequence:3})}
function check(v,label){if(!v)throw Error(label);console.log('PASS',label)}
async function main(){
  const [a,b]=await Promise.all([make('FlowerTestA'),make('FlowerTestB')]);
  let state=records();let first=state.stones.find(s=>s.x===0&&s.y===121&&s.z===0),second=state.stones.find(s=>s.x===8&&s.y===121&&s.z===0);
  check(!!first&&!!second&&first.owner===a.player.uuid,'stones and owners survived server restart');
  check(first.shared&&(state.players[b.player.uuid]||[]).includes(first.id),'share state and visitor activation survived restart');
  cmd('tp FlowerTestB 8.5 121 1.5');await wait(2500);use(b,8,121,0);await wait(2000);
  received=[];custom(b,'page|8|121|0|public:0');await wait(2000);
  check(received.some(menu=>menu.plaza&&menu.entries.some(e=>e.id===first.id)),'other player sees shared stone in plaza data');
  custom(b,'unlist|8|121|0|'+first.id);await wait(1500);state=records();check(state.stones.find(s=>s.id===first.id).shared,'non-OP cannot unlist');
  cmd('op FlowerTestB');await wait(2500);custom(b,'unlist|8|121|0|'+first.id);await wait(2000);state=records();
  check(!state.stones.find(s=>s.id===first.id).shared,'OP can unlist shared stone');
  check((state.players[b.player.uuid]||[]).includes(first.id),'unlisting preserves activation');
  cmd('recipe take FlowerTestA flowerstone:magic_stone');await wait(1000);
  cmd('recipe give FlowerTestA flowerstone:magic_stone');await wait(2000);
  const log=fs.readFileSync(path.join(root,'../server.log'),'utf8');
  check(/(?:Gave|Unlocked) \d+ recipes? (?:to|for) FlowerTestA/i.test(log),'server recognizes magic stone recipe');
  console.log('RESTART_AND_OP_PASS');a.quit();b.quit();fs.closeSync(fd);process.exit(0);
}
main().catch(e=>{console.error('RESTART_AND_OP_FAILED',e.stack);try{fs.closeSync(fd)}catch{}process.exit(1)});
setTimeout(()=>{console.error('RESTART_AND_OP_TIMEOUT');process.exit(1)},120000).unref();

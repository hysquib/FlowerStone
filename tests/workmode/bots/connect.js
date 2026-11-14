const mineflayer = require('mineflayer');
const names = ['FlowerTestA', 'FlowerTestB'];
let ready = 0;
const bots = names.map(name => {
  const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25578, username: name, auth: 'offline', version: '1.21.1' });
  bot.once('login', () => console.log(name, 'LOGIN'));
  bot.once('spawn', () => { console.log(name, 'SPAWN'); if (++ready === 2) { console.log('TWO_PLAYERS_READY'); setTimeout(() => { bots.forEach(b => b.quit()); process.exit(0); }, 1000); } });
  bot.on('kicked', reason => console.log(name, 'KICKED', JSON.stringify(reason)));
  bot.on('error', error => console.log(name, 'ERROR', error.message));
  bot.on('end', reason => console.log(name, 'END', reason));
  return bot;
});
setTimeout(() => { console.log('CONNECTION_TEST_TIMEOUT'); bots.forEach(b => b.quit()); process.exit(1); }, 45000);

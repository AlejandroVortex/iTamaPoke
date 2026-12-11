const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");
const src = fs.readFileSync(require("node:path").join(__dirname, "../web/main.js"), "utf8");
const bridge = src.slice(src.indexOf("// Android only:"), src.indexOf("// --- Sprite file picker"));
let actions = [], state = null, saves = 0, asleep = false, egg = false, starter = false, screen = "idle";
const Module = {};
for (const name of ["widget_resume","egg_tap","feed_berry","caress","clean","toggle_light"]) {
  Module["_tp_" + name] = () => { actions.push(name); if(name === "toggle_light") asleep = !asleep; };
}
const fns = { awaitingStarter:()=>starter, isEgg:()=>egg, sleeping:()=>asleep,
  name:()=>"Test",level:()=>3,fullness:()=>50,joy:()=>80,energy:()=>40,hygiene:()=>90,
  speciesId:()=>1,ceremony:()=>false,evolvingNow:()=>false,wildPromptActive:()=>false };
const AndroidWidget = { result(id,json){state=JSON.parse(json)}, snapshot(){}, error(id,e){throw Error(e)} };
const sandbox = {Module, fns, AndroidWidget, window:{AndroidWidget}, performance:{now:()=>1000},
  choice:"none",bathPending:false,feedMenuUntil:0,confirmUntil:0,console,
  get screen(){return screen}, saveNow:async()=>{saves++},loadSprite:async()=>null};
vm.createContext(sandbox);
vm.runInContext(bridge+"\nwidgetReady = true;",sandbox);
async function run(action) {
  sandbox.window.runWidgetAction(1, action);
  await vm.runInContext("widgetSerial",sandbox);
}
(async()=>{
  await run("feed"); assert.deepEqual(actions,["widget_resume","feed_berry"]); assert.equal(state.food,50);
  await run("care"); assert.equal(actions.at(-1),"caress");
  await run("clean"); assert.equal(actions.at(-1),"clean");
  await run("sleep"); assert.equal(state.asleep,true);
  await run("feed"); assert.equal(state.message,"Está durmiendo");
  await run("sleep"); assert.equal(state.asleep,false);
  egg=true; await run("care"); assert.equal(actions.at(-1),"egg_tap");
  starter=true; await run("feed"); assert.match(state.message,/inicial/);
  starter=false; egg=false; screen="game"; await run("clean"); assert.match(state.message,/Termina/);
  await run("refresh"); assert.equal(saves,10);
  console.log("Widget bridge: 10 action/state checks passed");
})().catch(e=>{console.error(e);process.exitCode=1});

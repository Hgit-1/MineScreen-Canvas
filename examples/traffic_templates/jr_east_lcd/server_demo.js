/* Node.js reference server: node server_demo.js
 * It demonstrates server-authoritative station progression. MineScreen servers should port only
 * the resulting traffic fields/template hash, never distribute JavaScript for clients to execute.
 */
"use strict";

var http = require("http");
var demo = require("./jr_east_lcd_generator.js");
var template = demo.createTemplate(20260726);
var tick = 0;

function updateState() {
    tick++;
    var pageIndex = tick % demo.pages.length;
    var data = template.demo;
    // Complete the page cycle before advancing, including JY30 → JY01.
    var index = data.next_index + (pageIndex === 0 ? 1 : 0);
    var modeIndex = (demo.modes.indexOf(data.mode) + (pageIndex === 0 ? 2 : 1)) % demo.modes.length;
    template = demo.createTemplateFromRoute(data.stations, index, data.seed,
        demo.modes[modeIndex], demo.pages[pageIndex]);
}

setInterval(updateState, 5000);

http.createServer(function (request, response) {
    response.setHeader("Access-Control-Allow-Origin", "*");
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Content-Type", "application/json; charset=utf-8");
    if (request.url === "/health") {
        response.end(JSON.stringify({ok: true}));
    } else if (request.url === "/template") {
        response.end(JSON.stringify(template));
    } else if (request.url === "/state") {
        response.end(JSON.stringify({template: template, traffic: template.traffic, updated_at: Date.now()}));
    } else {
        response.statusCode = 404;
        response.end(JSON.stringify({error: "Use /state, /template or /health"}));
    }
}).listen(8765, "127.0.0.1", function () {
    console.log("MineScreen LCD demo: http://127.0.0.1:8765/state");
});

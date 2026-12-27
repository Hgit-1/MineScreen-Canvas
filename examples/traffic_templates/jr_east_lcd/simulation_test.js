/* Run with node simulation_test.js. Exercise the same scenes as the browser and import worker. */
"use strict";
const assert = require("node:assert/strict");
const demo = require("./jr_east_lcd_generator.js");
const route = demo.allStations;
const original = JSON.stringify(route);
const sample = demo.createTemplate(20260726);
assert.deepEqual(sample, demo.createTemplate(20260726));
assert.equal(sample.traffic.current, "大崎");
assert.equal(sample.traffic.next, "品川");
assert.equal(sample.demo.page, "time");
const longLabel = demo.createTemplateFromRoute(route, 26, 42, "english", "time");
const foreground = longLabel.elements.filter(e => e.type === "text" && e.x > 0.78 && e.y > 0.75);
assert.deepEqual(foreground.map(e => e.text), ["Takanawa", "Gateway"]);
assert.ok(foreground[0].y + foreground[0].size / 20 <= foreground[1].y + 1e-6);
assert.ok(sample.elements.some(e => e.type === "line" && e.y2 === 1), "Arc must reach the bottom bezel");
assert.equal(route.length, 30);
for (const label of ["OSK", "Ōsaki", "Shinagawa", "Takanawa Gateway", "3", "5", "7", "9"]) {
    assert.ok(sample.elements.some(e => e.text === label), `Missing ${label}`);
}

function checkScene(template) {
    assert.equal(template.layout, "script_scene_v1");
    assert.equal(template.scene_profile, "jr_east_lcd_v1");
    assert.ok(template.elements.length <= 256);
    assert.ok(Buffer.byteLength(JSON.stringify(template)) <= 256 * 1024);
    for (const e of template.elements) {
        assert.ok(["rect", "ellipse", "text", "line"].includes(e.type));
        assert.match(e.color, /^#[0-9A-F]{8}$/i);
        for (const key of ["x", "y", "x2", "y2", "width", "height", "max_width"]) {
            if (key in e) assert.ok(e[key] >= 0 && e[key] <= 1, `${e.type} ${key}: ${e[key]}`);
        }
        if (e.type === "rect" || e.type === "ellipse") {
            assert.ok(e.x + e.width <= 1.000001 && e.y + e.height <= 1.000001);
        } else if (e.type === "text") {
            assert.ok(e.size >= 0.05 && e.size <= 4 && e.text && e.text.length <= 256);
            assert.ok(e.max_width > 0 && Math.abs(e.rotation) <= 180);
            if (e.vertical) assert.ok(e.y + e.size * e.text.length * 1.12 / 20 <= 1);
        } else {
            assert.ok(e.size >= 0.05 && e.size <= 64);
        }
    }
}

let count = 0;
for (const page of demo.pages) {
    for (const mode of demo.modes) {
        for (let i = 0; i < route.length; i++) {
            const scene = demo.createTemplateFromRoute(route, i + 1, 42, mode, page);
            checkScene(scene);
            assert.equal(scene.traffic.current, demo.stationName(route[i], mode));
            assert.equal(scene.traffic.next, demo.stationName(route[(i + 1) % route.length], mode));
            const binding = page === "platform" || page === "next" ? "${next}" : "${current}";
            assert.ok(scene.elements.some(e => e.text === binding));
            if (page === "loop") assert.equal(scene.elements.filter(e => e.vertical).length, route.length);
            count++;
        }
    }
}
const rotated = demo.chooseRoute(1234);
assert.equal(demo.createTemplateFromRoute(rotated, 31, 42, "japanese", "time").traffic.current, rotated[0].ja);
assert.equal(JSON.stringify(route), original);
console.log(`JR LCD: ${count} scenes passed`);

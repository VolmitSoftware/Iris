// node loader.cjs <module folder> <wasm|script>
'use strict';
const assert = require('node:assert/strict');
const {Worker, isMainThread, parentPort, workerData} = require('node:worker_threads');
const {load} = require('./module.cjs');

const [folder, build] = isMainThread ? process.argv.slice(2) : workerData;
const HILLS = {generator: {composite: [{style: {style: 'SIMPLEX', fracture: {style: 'CELLULAR'}}}]}, seed: 1337n};
const GRID = {x: 100, z: -50, step: 2, width: 16, height: 12, column: 8, row: 6};

function sampled(noise, grid = GRID) {
    const values = new Float64Array(grid.width * grid.height);
    noise.pack().open(HILLS).fill(values, grid);
    return values;
}

async function fills(noise) {
    const pack = noise.pack(), whole = sampled(noise), field = pack.open(HILLS);
    const halves = new Float64Array(whole.length);
    field.fill(halves, GRID, 0, 5);
    field.fill(halves.subarray(5 * GRID.width), GRID, 5, 12);
    assert.deepEqual(halves, whole);
    const single = new Float32Array(whole.length);
    field.fill(single, GRID);
    assert.deepEqual(single, Float32Array.from(whole));
    assert.deepEqual(sampled(noise, {...GRID, x: 100 - 8 * 2, z: -50 - 6 * 2, column: 0, row: 0}), whole);

    const progress = [], slow = new Float64Array(whole.length);
    assert.equal(await field.run(slow, GRID, {onRows: (from, to) => progress.push(to - from)}), true);
    assert.deepEqual(slow, whole);
    assert.equal(progress.reduce((sum, rows) => sum + rows), GRID.height);
}

function reads(noise) {
    const pack = noise.pack(), cut = pack.open({style: 'SIMPLEX', seed: 3}), columns = pack.open(HILLS);
    const places = Float64Array.of(-7.5, 40, 12, 100, -50, 3.25, 0, 0, -9), all = new Float64Array(3), last = new Float32Array(2);
    for (const field of [cut, columns]) {
        field.read(all, places);
        for (let place = 0; place < 3; place++) {
            const [x, z, y] = places.subarray(place * 3), one = new Float64Array(1);
            field.fill(one, {x, z, y: field.volume ? y : undefined, step: 4, width: 1, height: 1});
            assert.equal(all[place], one[0]);
        }
        field.read(last, places, 1);
        assert.deepEqual(last, Float32Array.from(all.subarray(1)));
    }
    assert.throws(() => cut.read(new Float32Array(2), places), RangeError);
    assert.throws(() => cut.read(all, places, 0, 4), RangeError);
    assert.throws(() => cut.read(all, places.subarray(1)), RangeError);
    assert.throws(() => cut.read(all, Array.from(places)), TypeError);
}

async function stops(noise) {
    const stop = new AbortController(), grid = {...GRID, width: 64, height: 100000}, field = noise.pack().open(HILLS);
    let rows = 0;
    const filled = field.run(new Float32Array(grid.width * grid.height), grid, {signal: stop.signal, onRows: (from, to) => {
        rows = to;
        setTimeout(() => stop.abort());
    }});
    assert.equal(await filled, false);
    assert.ok(rows > 0 && rows < grid.height);
}

function refuses(noise) {
    const pack = noise.pack(), field = pack.open(HILLS);
    const values = new Float32Array(GRID.width * GRID.height);
    assert.equal(field.volume, false);
    assert.equal(pack.open({style: 'SIMPLEX'}).volume, true);
    assert.throws(() => field.fill(values, {...GRID, y: 3}), /has a y/);
    assert.throws(() => field.fill(values, {...GRID, step: NaN}), /grid.step/);
    assert.throws(() => field.fill(values.subarray(1), GRID), RangeError);
    assert.throws(() => pack.open({generator: 'gone'}), (problem) => problem instanceof IrisNoise.Problem && problem.file === 'generators/gone.json');
    assert.throws(() => pack.open({style: 'GONE'}), (problem) => problem instanceof IrisNoise.Problem && problem.message.includes('GONE'));
    pack.put('generators/late.json', JSON.stringify(HILLS.generator));
    pack.open({generator: 'late'}).fill(values, GRID);
    pack.remove('generators/late.json');
    assert.throws(() => pack.open({generator: 'late'}), IrisNoise.Problem);
}

function worldPack(noise) {
    const pack = noise.pack(), put = (path, content) => pack.put(path, JSON.stringify(content));
    put('dimensions/world.json', {regions: ['north', 'south'], regionZoom: 0.02, continentZoom: 0.02, fluidHeight: 50, dimensionHeight: {min: -32, max: 200}});
    put('regions/north.json', {landBiomes: ['hill'], seaBiomes: ['sea']});
    put('regions/south.json', {landBiomes: ['hill', 'sea'], landBiomeZoom: 0.02});
    put('biomes/hill.json', {generators: [{generator: 'ground', min: 5, max: 60}]});
    put('biomes/sea.json', {generators: [{generator: 'ground', min: -30, max: -5}]});
    put('generators/ground.json', HILLS.generator);
    return {pack, put};
}

async function mapsWorlds(noise) {
    const {pack, put} = worldPack(noise), size = GRID.width * GRID.height;
    const world = pack.world({dimension: 'world', seed: '-6273188232032513096'});
    assert.deepEqual([world.regions, world.biomes, world.missing], [['north', 'south'], ['hill', 'sea'], []]);
    assert.deepEqual([world.bottom, world.top, world.fluid], [-32, 200, 50]);
    const whole = {region: new Uint16Array(size), biome: new Uint16Array(size), height: new Float32Array(size)};
    world.fill(whole, GRID);
    assert.ok(new Set(whole.region).size === 2 && new Set(whole.biome).size === 2 && new Set(whole.height).size > 50);
    const height = new Float64Array(size), biome = new Uint8Array(size), progress = [];
    world.fill({height}, GRID, 0, 5);
    assert.equal(await world.run({height, biome}, GRID, {onRows: (from, to) => progress.push(to - from)}), true);
    assert.deepEqual(Float32Array.from(height), whole.height);
    assert.deepEqual(Array.from(biome), Array.from(whole.biome));
    assert.equal(progress.reduce((sum, rows) => sum + rows), GRID.height);

    const lists = {land: new Uint16Array(size), sea: new Uint16Array(size), shore: new Uint16Array(size), cave: new Uint8Array(size), surface: new Uint16Array(size)};
    world.fill(lists, GRID);
    const keys = (cells) => Array.from(new Set(cells), (number) => world.biomes[number] ?? number).sort();
    assert.deepEqual(keys(lists.land), ['hill', 'sea']);
    assert.deepEqual(keys(lists.sea), [65535, 'sea']);
    assert.deepEqual(keys(lists.shore), [65535]);

    const stop = new AbortController();
    assert.equal(await world.run({height}, GRID, {signal: stop.signal, onRows: () => stop.abort()}), false);
    assert.throws(() => world.fill({height: height.subarray(1)}, GRID), RangeError);
    assert.throws(() => world.fill({height}, {...GRID, y: 3}), /has a y/);
    assert.throws(() => world.fill({heights: height}, GRID), TypeError);
    assert.throws(() => pack.world({seed: 3}), TypeError);

    put('biomes/hill.json', {generators: [{generator: 'ground', min: 5, max: 60}], layers: [{}]});
    assert.equal(pack.world({dimension: 'world', seed: -6273188232032513096n}).revision, world.revision);
    put('generators/ground.json', {composite: [{style: {style: 'STATIC'}}]});
    const changed = pack.world({dimension: 'world', seed: -6273188232032513096n}), after = new Float32Array(size);
    assert.ok(changed.revision > world.revision);
    changed.fill({height: after}, GRID);
    assert.notDeepEqual(after, whole.height);
    world.fill({height: after}, GRID);
    assert.deepEqual(after, whole.height, 'A world that is open keeps the files as they were');
}

(async () => {
    const noise = await load(folder, build);
    if (!isMainThread) {
        parentPort.postMessage(sampled(noise));
        return;
    }
    await fills(noise);
    reads(noise);
    await stops(noise);
    refuses(noise);
    await mapsWorlds(noise);
    const answers = await Promise.all([1, 2, 3].map(() => new Promise((resolve, reject) =>
        new Worker(__filename, {workerData: [folder, build]}).once('message', resolve).once('error', reject))));
    for (const answer of answers) {
        assert.deepEqual(answer, sampled(noise));
    }
})();

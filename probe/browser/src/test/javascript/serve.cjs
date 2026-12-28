// node serve.cjs <module folder> <wasm|script> <requests.json> <answers.json>
'use strict';
const {readFileSync, writeFileSync} = require('node:fs');
const {load} = require('./module.cjs');

const [folder, build, requests, answers] = process.argv.slice(2);

function described(problem) {
    return problem && {file: problem.file, at: problem.at, message: problem.message, limit: problem.limit};
}

function read(pack, open, places) {
    const values = new Float64Array(places.length / 3);
    pack.open(open).read(values, Float64Array.from(places));
    return {values: Buffer.from(values.buffer).toString('base64')};
}

function field(pack, open, grid) {
    const values = new Float64Array(grid.width * grid.height);
    pack.open(open).fill(values, grid);
    return {values: Buffer.from(values.buffer).toString('base64')};
}

const TARGETS = ['region', 'biome', 'height', 'land', 'sea', 'shore', 'cave', 'surface'];

function map(pack, world, grid, targets = TARGETS, grounds = []) {
    const size = grid.width * grid.height, opened = pack.world(world);
    const arrays = Object.fromEntries(targets.map((name) => [name, name === 'height' ? new Float64Array(size) : new Uint16Array(size)]));
    opened.fill(arrays, grid);
    const {height, ...numbers} = arrays;
    return {
        colors: Object.fromEntries(opened.biomes.map((name, index) => [name, opened.colors[index]]).filter(([, color]) => color)),
        ground: grounds.map(([x, z]) => opened.ground(x, z)),
        missing: opened.missing, bendStep: opened.bendStep, bottom: opened.bottom, top: opened.top, fluid: opened.fluid,
        ...Object.fromEntries(Object.entries(numbers).map(([name, cells]) => {
            const keys = name === 'region' ? opened.regions : opened.biomes;
            return [name, Array.from(cells, (number) => number === 65535 ? '' : keys[number])];
        })),
        values: height && Buffer.from(height.buffer).toString('base64')
    };
}

function dig(pack, cave, box) {
    const opened = pack.cave(cave), view = opened.view(box);
    const layer = box.width * box.depth, cells = new Uint8Array(layer * box.height);
    for (let piece = 0; piece < view.pieces; piece++) {
        view.carve(piece);
    }
    view.cells(cells);
    const density = opened.density && new Float64Array(cells.length);
    for (let y = 0; density && y < box.height; y++) {
        view.density(density.subarray(y * layer), y);
    }
    return {
        seed: opened.seed, biomes: opened.biomes, cells: Buffer.from(cells.buffer).toString('base64'),
        ...(density && {values: Buffer.from(density.buffer).toString('base64')})
    };
}

function packOf(noise, files) {
    const pack = noise.pack();
    for (const [path, text] of Object.entries(files)) {
        pack.put(path, text);
    }
    return pack;
}

function answer(pack, {check, open, world, chests, cave, box, grid, targets, places, grounds, solids, ores, blocks}) {
    if (check !== undefined) {
        return described(pack.check(check));
    }
    try {
        return ores ? Array.from(pack.ores(ores).read(Int32Array.from(blocks))) : solids ? Array.from(pack.world(world).solids(...solids))
            : chests ? Array.from(pack.chests(chests)) : world ? map(pack, world, grid, targets, grounds) : cave ? dig(pack, cave, box)
            : places ? read(pack, open, places) : field(pack, open, grid);
    } catch (problem) {
        if (!(problem instanceof IrisNoise.Problem)) {
            throw problem;
        }
        return described(problem);
    }
}

(async () => {
    const noise = await load(folder, build);
    const {files, asked} = JSON.parse(readFileSync(requests, 'utf8'));
    const pack = packOf(noise, files);
    writeFileSync(answers, JSON.stringify({styles: noise.styles, answers: asked.map((request) => {
        for (const [path, text] of Object.entries(request.change || {})) {
            files[path] = text;
            pack.put(path, text);
        }
        return answer(request.fresh ? packOf(noise, files) : pack, request);
    })}));
})();

// node serve.cjs <module folder> <wasm|script> <requests.json> <answers.json>
'use strict';
const {readFileSync, writeFileSync} = require('node:fs');
const {load} = require('./module.cjs');

const [folder, build, requests, answers] = process.argv.slice(2);

function described(problem) {
    return problem && {file: problem.file, at: problem.at, message: problem.message};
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

function map(pack, world, grid, targets = TARGETS) {
    const size = grid.width * grid.height, opened = pack.world(world);
    const arrays = Object.fromEntries(targets.map((name) => [name, name === 'height' ? new Float64Array(size) : new Uint16Array(size)]));
    opened.fill(arrays, grid);
    const {height, ...numbers} = arrays;
    return {
        missing: opened.missing, bottom: opened.bottom, top: opened.top, fluid: opened.fluid,
        ...Object.fromEntries(Object.entries(numbers).map(([name, cells]) => {
            const keys = name === 'region' ? opened.regions : opened.biomes;
            return [name, Array.from(cells, (number) => number === 65535 ? '' : keys[number])];
        })),
        values: height && Buffer.from(height.buffer).toString('base64')
    };
}

function packOf(noise, files) {
    const pack = noise.pack();
    for (const [path, text] of Object.entries(files)) {
        pack.put(path, text);
    }
    return pack;
}

function answer(pack, {check, open, world, chests, grid, targets, places}) {
    if (check !== undefined) {
        return described(pack.check(check));
    }
    try {
        return chests ? Array.from(pack.chests(chests)) : world ? map(pack, world, grid, targets) : places ? read(pack, open, places) : field(pack, open, grid);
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

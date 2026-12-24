'use strict';
const {readFileSync} = require('node:fs');
const {join} = require('node:path');
const {setFlagsFromString} = require('node:v8');
const {runInThisContext} = require('node:vm');

if (Number(process.versions.node.split('.')[0]) < 25) {
    setFlagsFromString('--experimental-wasm-exnref');
}

/** Loads the files as a page does, with script tags. */
exports.load = async (folder, build) => {
    const run = (name) => runInThisContext(readFileSync(join(folder, name), 'utf8'), {filename: name});
    run('noise.js');
    if (build === 'script') {
        run('noise-script.js');
        return IrisNoise.load();
    }
    if (!IrisNoise.wasm) {
        throw new Error('This Node cannot run the WebAssembly build. It needs version 24 or a newer one.');
    }
    return IrisNoise.load({wasm: readFileSync(join(folder, 'noise.wasm'))});
};

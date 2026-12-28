// node memory.cjs <module folder> <wasm|script>: names that a formula used once and the engine then cleaned up can be used again
'use strict';
const assert = require('node:assert/strict');
const {setFlagsFromString} = require('node:v8');
const {runInNewContext} = require('node:vm');
const {load} = require('./module.cjs');

setFlagsFromString('--expose-gc');
const collect = runInNewContext('gc');
const turn = () => new Promise((resolve) => setImmediate(resolve));

(async () => {
    const noise = await load(process.argv[2], process.argv[3]);
    const formula = (round) => ({variables: [{name: `slope${round}`, staticValue: 3}], expression: `slope${round} * x + ${round}`});
    const value = (round) => {
        const values = new Float64Array(1);
        noise.pack().open({expression: formula(round)}).fill(values, {x: 64, z: 0, step: 1, width: 1, height: 1});
        return values[0];
    };
    for (let round = 0; round < 20; round++) {
        assert.equal(value(round), 192 + round);
        await turn();
        collect();
        // Nothing has told the module yet that the names are gone.
        assert.equal(value(round), 192 + round);
    }
})().catch((failure) => {
    console.error(failure);
    process.exit(1);
});

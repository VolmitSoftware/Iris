/*
 * Iris noise and base terrain in a browser. A classic script, so that a page opened from a file and a worker made from a Blob can load
 * it. It takes the WebAssembly build as bytes, or uses the script build when noise-script.js was loaded before.
 */
(function () {
    'use strict';

    const SLICE = 8;

    // A struct type and a try_table: the youngest parts of WebAssembly that the module needs.
    const FEATURES = new Uint8Array([
        0, 97, 115, 109, 1, 0, 0, 0, 1, 8, 2, 95, 1, 127, 1, 96, 0, 0, 3, 2, 1, 1,
        10, 13, 1, 11, 0, 2, 64, 31, 64, 1, 2, 0, 11, 11, 11]);

    /**
     * What keeps noise from being drawn: the pack file, the JSON path in it (both may be empty), the message and whether
     * it is a limit of the preview, so that a server can use the pack.
     */
    class Problem extends Error {
        constructor(file, at, message, kind) {
            super(message);
            this.name = 'IrisNoise.Problem';
            this.file = file;
            this.at = at;
            this.limit = kind === 'limit';
        }
    }

    function guarded(action) {
        let found;
        try {
            found = action();
        } catch (failure) {
            throw new Problem('', '', String(failure && failure.message || failure), '');
        }
        if (Array.isArray(found)) {
            throw new Problem(...found);
        }
        return found;
    }

    /** The upper and the lower 32 bits of a seed. */
    function halves(seed) {
        const whole = BigInt.asIntN(64, BigInt(seed));
        return [Number(whole >> 32n), Number(BigInt.asIntN(32, whole))];
    }

    function checkGrid(grid, volume) {
        for (const name of ['x', 'z', 'step']) {
            if (!Number.isFinite(grid[name])) {
                throw new TypeError(`grid.${name} is not a number`);
            }
        }
        for (const name of ['width', 'height']) {
            if (!Number.isInteger(grid[name]) || grid[name] < 1) {
                throw new TypeError(`grid.${name} is not a positive whole number`);
            }
        }
        if (grid.y !== undefined && !(volume && Number.isFinite(grid.y))) {
            throw new TypeError(volume ? 'grid.y is not a number' : 'Only a style or an expression has a y');
        }
    }

    // A timer would wait 4 ms. One channel for all turns would keep Node from ever running its timers.
    function waitingMessages() {
        return new Promise((resolve) => {
            const {port1, port2} = new MessageChannel();
            port1.onmessage = () => {
                port1.close();
                resolve();
            };
            port2.postMessage(null);
        });
    }

    function checkRows(target, grid, from, to) {
        if (target.length < (to - from) * grid.width) {
            throw new RangeError('The target is shorter than the rows');
        }
    }

    /** Fills the grid row by row and lets messages through every few milliseconds. */
    async function inSlices(grid, {signal, onRows} = {}, fill) {
        let from = 0;
        while (from < grid.height) {
            if (signal && signal.aborted) {
                return false;
            }
            const end = performance.now() + SLICE;
            let to = from;
            do {
                fill(to * grid.width, to, ++to);
            } while (to < grid.height && performance.now() < end);
            if (onRows) {
                onRows(from, to);
            }
            from = to;
            await waitingMessages();
        }
        return !(signal && signal.aborted);
    }

    class Field {
        #noise;

        constructor(noise) {
            this.#noise = noise;
            /** Whether a grid may have a y. */
            this.volume = noise.isVolume();
        }

        /** Writes the rows from..to-1 of the grid; target[0] is the first cell of row from. */
        fill(target, grid, from = 0, to = grid.height) {
            checkGrid(grid, this.volume);
            checkRows(target, grid, from, to);
            const {x, y, z, step, width, column = 0, row = 0} = grid;
            guarded(() => y === undefined
                ? this.#noise.fill(target, x, z, step, column, row, width, from, to)
                : this.#noise.fillAt(y, target, x, z, step, column, row, width, from, to));
        }

        /**
         * Writes the values of the places from..to-1; target[0] belongs to place from. places is a Float64Array with
         * x, z and y of one place after the other. A field without a volume ignores the y.
         */
        read(target, places, from = 0, to = places.length / 3) {
            if (!(places instanceof Float64Array)) {
                throw new TypeError('The places are not a Float64Array');
            }
            if (!Number.isInteger(from) || !Number.isInteger(to) || from < 0 || places.length < to * 3) {
                throw new RangeError('There are no such places');
            }
            if (target.length < to - from) {
                throw new RangeError('The target is shorter than the places');
            }
            guarded(() => this.#noise.read(target, places.subarray(from * 3, to * 3)));
        }

        /**
         * Writes the whole grid and lets messages through every few milliseconds. Resolves to false when the signal
         * stopped it. Calls onRows(from, to) for the rows that are ready.
         */
        async run(target, grid, options) {
            checkGrid(grid, this.volume);
            return inSlices(grid, options, (start, from, to) => this.fill(target.subarray(start), grid, from, to));
        }
    }

    /** In the order of their bits. All but the region and the height are biomes. */
    const TARGETS = ['region', 'biome', 'height', 'land', 'sea', 'shore', 'cave', 'surface'];

    /**
     * Regions, biomes and heights before the rivers. The height is the world Y of the ground without 3D terrain. The
     * biome is the one the engine starts from, and surface what it becomes where the ground meets the fluid. land, sea
     * and shore are the picks from the lists of the region before their children, cave is the biome of the caves.
     */
    class World {
        #world;

        constructor(world) {
            this.#world = world;
            /** Load keys. The targets receive indices into these lists, 65535 where the region lists no such biome. */
            this.regions = Array.from(world.regions());
            this.biomes = Array.from(world.biomes());
            /** #rrggbb for the biomes that come with the land of another dimension, empty for those of the pack. */
            this.colors = Array.from(world.colors());
            /** What the pack has and fill does not show: 'rivers', 'terrain3D', which solids shows, 'terrainTransform'. */
            this.missing = Array.from(world.missing());
            /**
             * The most blocks between two cells of a grid whose heights show how the ground bends where land from
             * another dimension begins, 0 where none does.
             */
            this.bendStep = world.bendStep();
            /** World Y of the lowest block, of the height limit and of the fluid. */
            this.bottom = world.bottom();
            this.top = world.top();
            this.fluid = world.fluid();
            /** Grows when a change to the pack can show in this world. */
            this.revision = world.revision();
        }

        /**
         * Writes the rows from..to-1 of the grid into the typed arrays that targets has, by the names of TARGETS. A
         * cell shows the block column that its position lies in.
         */
        fill(targets, grid, from = 0, to = grid.height) {
            checkGrid(grid, false);
            const unknown = Object.keys(targets).find((name) => !TARGETS.includes(name));
            if (unknown) {
                throw new TypeError(`A world has no ${unknown}`);
            }
            const arrays = [];
            let bits = 0;
            TARGETS.forEach((name, bit) => {
                if (targets[name]) {
                    checkRows(targets[name], grid, from, to);
                    arrays.push(targets[name]);
                    bits |= 1 << bit;
                }
            });
            const {x, z, step, width, column = 0, row = 0} = grid;
            guarded(() => this.#world.fill(bits, arrays, x, z, step, column, row, width, from, to));
        }

        /**
         * The blocks of the land of another dimension around the column x, z, as its biome usually has them: the fluid
         * over the ground or an empty name, then the ground from the top down. Empty in a column of Iris.
         */
        ground(x, z) {
            return Array.from(this.#world.ground(x, z));
        }

        /**
         * The solid blocks of width x depth columns with their 3D terrain, by rows from the column x, z. The Int32Array
         * has for each column how many runs it has, then the lowest and the highest block of each above the bottom.
         */
        solids(x, z, width, depth) {
            if (![x, z, width, depth].every(Number.isInteger) || width < 1 || depth < 1) {
                throw new RangeError('There are no such columns');
            }
            const answer = {};
            guarded(() => this.#world.solids(x, z, width, depth, answer));
            return answer.values;
        }

        /** Like the run of a field. */
        async run(targets, grid, options) {
            checkGrid(grid, false);
            const given = Object.entries(targets).filter(([, target]) => target);
            return inSlices(grid, options, (start, from, to) =>
                this.fill(Object.fromEntries(given.map(([name, target]) => [name, target.subarray(start)])), grid, from, to));
        }
    }

    /** The ores of one list. */
    class Ores {
        #ores;

        constructor(ores) {
            this.#ores = ores;
        }

        /**
         * The place in the list of the ore at each block, -1 where none lies. places is an Int32Array with x, z and the
         * height above the bottom of one block after the other.
         */
        read(places) {
            if (!(places instanceof Int32Array)) {
                throw new TypeError('The places are not an Int32Array');
            }
            const answer = {};
            guarded(() => this.#ores.read(places, answer));
            return answer.values;
        }
    }

    /** What a block of a cave is, by the lower 4 bits of its cell. The other bits are the place of its biome from 1. */
    const CELLS = ['rock', 'open', 'pillar', 'water', 'lava', 'palette', 'rejected'];

    /** The blocks of a box, listed by their height, then by z, then by x. */
    class CaveView {
        #view;
        #size;

        constructor(view, {width, height, depth}) {
            this.#view = view;
            this.#size = {width, height, depth};
            /** Every piece has to be carved before the first read. */
            this.pieces = view.pieces();
        }

        carve(piece) {
            guarded(() => this.#view.carve(piece));
        }

        cells(target) {
            const {width, height, depth} = this.#size;
            checkRows(target, {width: width * depth}, 0, height);
            guarded(() => this.#view.cells(target));
        }

        /** The density of one layer. Only a cave of noise has one. */
        density(target, layer) {
            checkRows(target, {width: this.#size.width * this.#size.depth}, 0, 1);
            guarded(() => this.#view.density(target, layer));
        }
    }

    /** One cave on its own under flat ground, carved as Iris carves it. */
    class Cave {
        #cave;

        constructor(cave) {
            this.#cave = cave;
            this.seed = cave.seed();
            this.biomes = Array.from(cave.biomes());
            this.density = cave.hasDensity();
        }

        /** A box of width x height x depth blocks from x, y and z. Its columns are step blocks apart. */
        view(box) {
            const values = ['x', 'y', 'z', 'width', 'height', 'depth', 'step'].map((name) => {
                const value = name === 'step' && box.step === undefined ? 1 : box[name];
                if (!Number.isInteger(value)) {
                    throw new TypeError(`box.${name} is not a whole number`);
                }
                return value;
            });
            return new CaveView(guarded(() => this.#cave.view(...values)), box);
        }
    }

    class Pack {
        #files;

        constructor(files) {
            this.#files = files;
        }

        /** Sets a file by its path in the pack, for example generators/hills.json. */
        put(path, text) {
            this.#files.put(path, text);
        }

        remove(path) {
            this.#files.remove(path);
        }

        /** The problem of a file or of one it refers to, null when there is none. */
        check(path) {
            try {
                guarded(() => this.#files.check(path));
                return null;
            } catch (problem) {
                return problem;
            }
        }

        /**
         * Opens a dimension by its key, as the engine would generate it with this seed. Opened again after a change it
         * keeps all that does not depend on the changed files. Throws a Problem, also for what a world here cannot
         * show: landmarks, and image maps that set regions, biomes or the terrain height.
         */
        world({dimension, seed = 0}) {
            if (typeof dimension !== 'string') {
                throw new TypeError('Name a dimension');
            }
            const world = guarded(() => this.#files.world(dimension, ...halves(seed)));
            guarded(() => world.problem());
            return new World(world);
        }

        /**
         * Fills the chests from..to-1 with a loot table of the pack. Returns the 27 slots of the first one, each with
         * the place of an entry in the table and its amount, or with -1 and 0 when it is empty, and behind them for
         * each entry how many of the chests hold it. sizes has how many of an entry one slot takes, else it is 64.
         * Throws a Problem.
         */
        chests({table, from = 0, to = from + 1, sizes = []}) {
            if (typeof table !== 'string') {
                throw new TypeError('Name a loot table');
            }
            if (!Number.isInteger(from) || !Number.isInteger(to) || to <= from) {
                throw new RangeError('There are no such chests');
            }
            const answer = {};
            guarded(() => this.#files.chests(table, from, to, Int32Array.from(sizes), answer));
            return answer.values;
        }

        /**
         * Opens a cave from the content of its file. Its key decides what a shape without a seed looks like, offset moves
         * a shape to another seed, and ground is the world Y of the ground above it. Throws a Problem.
         */
        cave({cave, key, dimension, seed = 0, offset = 0, ground}) {
            if (typeof key !== 'string' || typeof dimension !== 'string' || !Number.isInteger(ground)) {
                throw new TypeError('Name the key, the dimension and the ground');
            }
            const opened = guarded(() => this.#files.cave(JSON.stringify(cave), key, dimension, ...halves(seed), ...halves(offset), ground));
            guarded(() => opened.problem());
            return new Cave(opened);
        }

        /** Opens a list of ores as a biome, a region or a dimension has it. Throws a Problem. */
        ores({ores, seed = 0}) {
            const opened = guarded(() => this.#files.ores(JSON.stringify(ores), ...halves(seed)));
            guarded(() => opened.problem());
            return new Ores(opened);
        }

        /** Opens {generator}, {expression} or {style}: a key in the pack or the object itself. Throws a Problem. */
        open({generator, expression, style, seed = 0}) {
            const open = (kind, text, content) => guarded(() => this.#files.open(kind, text, content, ...halves(seed)));
            const keyed = (kind, value) => typeof value === 'string' ? open(kind, value, false) : open(kind, JSON.stringify(value), true);
            let noise;
            if (generator !== undefined) {
                noise = keyed('GENERATOR', generator);
            } else if (expression !== undefined) {
                noise = keyed('EXPRESSION', expression);
            } else if (style !== undefined) {
                const named = typeof style === 'string' && !style.startsWith('snippet/');
                noise = open('STYLE', JSON.stringify(named ? {style} : style), true);
            } else {
                throw new TypeError('Name a generator, an expression or a style');
            }
            guarded(() => noise.problem());
            return new Field(noise);
        }
    }

    globalThis.IrisNoise = {
        Problem,
        CELLS,

        /** Whether this browser can run the WebAssembly build. */
        wasm: typeof WebAssembly === 'object' && WebAssembly.validate(FEATURES),

        /** Starts the WebAssembly build from its bytes, or the script build without them. */
        async load({wasm} = {}) {
            if (!wasm && !globalThis.IrisNoiseScript) {
                throw new Error('Pass the bytes of noise.wasm or load noise-script.js first');
            }
            const module = wasm ? (await TeaVM.wasmGC.load(wasm)).exports : globalThis.IrisNoiseScript();
            return {
                /** The names of the noise styles in the order of Iris. */
                styles: Array.from(module.styles()),
                pack: () => new Pack(module.pack())
            };
        }
    };
})();

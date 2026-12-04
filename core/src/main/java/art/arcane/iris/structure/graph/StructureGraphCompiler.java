package art.arcane.iris.structure.graph;

import art.arcane.iris.structure.placement.IrisStructure;

import java.util.List;
import java.util.Objects;

/**
 * Compiles a structure's jigsaw graph: it loads every referenced pool, piece and object, checks the authored
 * metadata, walks what an assembly can reach, checks that the reachable graph can satisfy its rules, and samples
 * real assemblies of a valid graph. Problems become diagnostics on the compilation rather than exceptions.
 */
public final class StructureGraphCompiler {
    private StructureGraphCompiler() {
    }

    public static StructureGraphCompilation compile(IrisStructure structure, StructureGraphResolver resolver) {
        IrisStructure activeStructure = Objects.requireNonNull(structure);
        StructureGraphResolver activeResolver = Objects.requireNonNull(resolver);
        StructureGraphDiagnosticLog diagnostics = new StructureGraphDiagnosticLog();
        StructureGraphClosure closure = new StructureGraphClosureLoader(activeStructure, activeResolver, diagnostics)
                .load();
        StructureGraphFallbackCycles.report(closure.graph().pools(), diagnostics);
        StructureGraphReachability reachability = new StructureGraphReachability(closure, diagnostics);
        reachability.analyze();
        new StructureGraphFeasibility(closure, reachability, diagnostics).validate();
        CompiledStructureGraph graph = closure.graph().build();
        StructureGraphCompilation validated = StructureGraphCompilation.builder(graph)
                .diagnostics(diagnostics.diagnostics())
                .build();
        List<StructureGraphAssemblySample> samples = StructureGraphAssemblySampler.sample(validated, diagnostics);
        StructureGraphAssemblySampler.reportPieceCapHits(samples, diagnostics);
        return StructureGraphCompilation.builder(graph)
                .diagnostics(diagnostics.diagnostics())
                .assemblySamples(samples)
                .build();
    }
}

package art.arcane.iris.studio.jigsaw;

record JigsawStudioBayReadiness(
        boolean ready,
        String failure,
        int requiredChunks,
        int generatedChunks,
        int hydratedChunks
) {
}

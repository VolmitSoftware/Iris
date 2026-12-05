package art.arcane.iris.world.history;

/** A boundary catalog encoded for publication, with the identity its loaded form will report. */
record PublishedBoundaryCatalog(String identity, byte[] encoded) {
}

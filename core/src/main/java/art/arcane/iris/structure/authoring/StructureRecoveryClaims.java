/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.authoring;

import art.arcane.iris.structure.authoring.StructureTransactionWriter.PreparedRemovalToken;
import art.arcane.iris.structure.authoring.StructureTransactionWriter.RecoveryOwner;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The claim a datapack coordinator leaves in a prepared removal so that only it recovers the removal, and the
 * check that the coordinator's own journal really lists that removal.
 */
final class StructureRecoveryClaims {
    private static final String CLAIM_FILE = "external-coordinator.json";
    private static final int CLAIM_SCHEMA = 1;
    private static final int MAX_CLAIM_BYTES = 64 * 1024;
    private static final int MAX_COORDINATOR_JOURNAL_BYTES = 4 * 1024 * 1024;
    private static final int COORDINATOR_JOURNAL_SCHEMA = 2;
    private static final String COORDINATOR_TRANSACTIONS_DIRECTORY = ".iris-datapack-transactions";
    private static final Gson GSON = new Gson();

    private final StructureFileOperations files;
    private final Path packRoot;

    StructureRecoveryClaims(StructureFileOperations files, Path packRoot) {
        this.files = files;
        this.packRoot = packRoot;
    }

    private record RecoveryClaim(
            int schemaVersion,
            String coordinatorTransactionRoot,
            UUID coordinatorTransactionId,
            UUID claimId
    ) {
    }

    static Path validateOwnerRoot(Path root) {
        Path normalized = root.toAbsolutePath().normalize();
        Path parent = Objects.requireNonNull(normalized.getParent(), "recovery owner parent");
        Path parentName = Objects.requireNonNull(parent.getFileName(), "recovery owner directory");
        Path transactionName = Objects.requireNonNull(normalized.getFileName(), "recovery owner transaction");
        if (!COORDINATOR_TRANSACTIONS_DIRECTORY.equals(parentName.toString())) {
            throw new IllegalArgumentException("Recovery owner is outside the datapack transaction directory");
        }
        try {
            UUID.fromString(transactionName.toString());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Recovery owner has an invalid transaction directory", e);
        }
        try {
            if (Files.isSymbolicLink(parent) || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalArgumentException("Recovery owner transaction parent is unsafe");
            }
            return parent.toRealPath().resolve(transactionName.toString());
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to resolve recovery owner transaction parent", e);
        }
    }

    void write(Path transactionRoot, RecoveryOwner owner) throws IOException {
        RecoveryClaim claim = new RecoveryClaim(
                CLAIM_SCHEMA,
                owner.transactionRoot().toString(),
                owner.transactionId(),
                owner.claimId()
        );
        byte[] claimContent = GSON.toJson(claim).getBytes(StandardCharsets.UTF_8);
        if (claimContent.length > MAX_CLAIM_BYTES) {
            throw new IOException("External recovery claim exceeds " + MAX_CLAIM_BYTES + " bytes");
        }
        Path claimPath = transactionRoot.resolve(CLAIM_FILE);
        files.writeNew(claimPath, claimContent);
        files.forceFile(claimPath);
        files.forceDirectory(transactionRoot);
    }

    boolean hasActiveOwner(Path transactionRoot, UUID transactionId) throws IOException {
        Path claimPath = transactionRoot.resolve(CLAIM_FILE);
        if (!files.exists(claimPath)) {
            return false;
        }
        RecoveryClaim claim = read(claimPath);
        RecoveryOwner owner;
        try {
            owner = new RecoveryOwner(
                    Path.of(claim.coordinatorTransactionRoot()),
                    claim.coordinatorTransactionId(),
                    claim.claimId()
            );
        } catch (RuntimeException e) {
            throw new IOException("Invalid external recovery claim at " + claimPath, e);
        }
        return coordinatorReferencesClaim(
                new PreparedRemovalToken(packRoot, transactionId),
                owner
        );
    }

    void verify(
            Path transactionRoot,
            UUID transactionId,
            RecoveryOwner owner
    ) throws IOException {
        Path claimPath = transactionRoot.resolve(CLAIM_FILE);
        RecoveryClaim claim = read(claimPath);
        if (!Objects.equals(claim.coordinatorTransactionRoot(), owner.transactionRoot().toString())
                || !Objects.equals(claim.coordinatorTransactionId(), owner.transactionId())
                || !Objects.equals(claim.claimId(), owner.claimId())) {
            throw new IOException("Prepared removal recovery claim does not match its datapack coordinator");
        }
        if (!coordinatorReferencesClaim(new PreparedRemovalToken(packRoot, transactionId), owner)) {
            throw new IOException("Prepared removal recovery coordinator was not durably published");
        }
    }

    private RecoveryClaim read(Path claimPath) throws IOException {
        if (!files.isRegularFile(claimPath)) {
            throw new IOException("Invalid external recovery claim " + claimPath);
        }
        byte[] content = StructurePackPaths.readBounded(
                claimPath,
                MAX_CLAIM_BYTES,
                "External recovery claim"
        );
        try {
            RecoveryClaim claim = GSON.fromJson(
                    new String(content, StandardCharsets.UTF_8),
                    RecoveryClaim.class
            );
            if (claim == null || claim.schemaVersion() != CLAIM_SCHEMA
                    || claim.coordinatorTransactionRoot() == null
                    || claim.coordinatorTransactionId() == null || claim.claimId() == null) {
                throw new IOException("Incomplete external recovery claim " + claimPath);
            }
            return claim;
        } catch (RuntimeException e) {
            throw new IOException("Invalid external recovery claim " + claimPath, e);
        }
    }

    /**
     * True when the coordinator's journal lists this removal under this claim. A coordinator that never got as
     * far as a readable journal owns nothing; one whose journal names something else is an error.
     */
    private boolean coordinatorReferencesClaim(
            PreparedRemovalToken token,
            RecoveryOwner owner
    ) throws IOException {
        Path ownerRoot = owner.transactionRoot();
        Path journalPath = coordinatorJournalPath(ownerRoot);
        if (journalPath == null) {
            return false;
        }
        JsonObject journal = readCoordinatorJournal(ownerRoot, journalPath);
        if (journal == null) {
            return false;
        }
        requireRemovalJournalOf(journal, owner);
        if (listsClaim(journal.getAsJsonArray("editables"), token, owner)) {
            return true;
        }
        throw new IOException("External recovery owner journal does not contain its claimed structure transaction");
    }

    /** The coordinator's journal, or null when the coordinator directory is absent or still empty. */
    private static Path coordinatorJournalPath(Path ownerRoot) throws IOException {
        Path ownerParent = Objects.requireNonNull(ownerRoot.getParent(), "recovery owner parent");
        if (Files.isSymbolicLink(ownerParent) || Files.isSymbolicLink(ownerRoot)) {
            throw new IOException("External recovery owner path contains a symbolic link: " + ownerRoot);
        }
        if (!Files.exists(ownerRoot, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (!Files.isDirectory(ownerRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("External recovery owner is not a directory: " + ownerRoot);
        }
        Path committed = ownerRoot.resolve("journal.json");
        Path next = ownerRoot.resolve("journal.next.json");
        Path journalPath;
        if (Files.exists(committed, LinkOption.NOFOLLOW_LINKS)) {
            journalPath = committed;
        } else if (Files.exists(next, LinkOption.NOFOLLOW_LINKS)) {
            journalPath = next;
        } else {
            try (Stream<Path> contents = Files.list(ownerRoot)) {
                if (contents.findAny().isEmpty()) {
                    return null;
                }
            }
            throw new IOException("External recovery owner has no transaction journal: " + ownerRoot);
        }
        if (Files.isSymbolicLink(journalPath)
                || !Files.isRegularFile(journalPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Invalid external recovery owner journal " + journalPath);
        }
        return journalPath;
    }

    /** The parsed journal, or null when it is an unreadable next journal that is the only thing written yet. */
    private static JsonObject readCoordinatorJournal(Path ownerRoot, Path journalPath) throws IOException {
        try {
            return JsonParser.parseString(new String(
                    StructurePackPaths.readBounded(
                            journalPath,
                            MAX_COORDINATOR_JOURNAL_BYTES,
                            "External recovery owner journal"
                    ),
                    StandardCharsets.UTF_8
            )).getAsJsonObject();
        } catch (RuntimeException e) {
            if (journalPath.equals(ownerRoot.resolve("journal.next.json")) && isOnlyOwnerArtifact(ownerRoot, journalPath)) {
                return null;
            }
            throw new IOException("Invalid external recovery owner journal " + journalPath, e);
        }
    }

    private static void requireRemovalJournalOf(JsonObject journal, RecoveryOwner owner) throws IOException {
        if (!journal.has("schemaVersion") || journal.get("schemaVersion").getAsInt() != COORDINATOR_JOURNAL_SCHEMA
                || !journal.has("transactionId")
                || !owner.transactionId().toString().equals(journal.get("transactionId").getAsString())
                || !journal.has("operation") || !"REMOVE".equals(journal.get("operation").getAsString())
                || !journal.has("editables") || !journal.get("editables").isJsonArray()) {
            throw new IOException("External recovery owner journal does not match its claim");
        }
    }

    private boolean listsClaim(JsonArray editables, PreparedRemovalToken token, RecoveryOwner owner) {
        for (JsonElement element : editables) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject editable = element.getAsJsonObject();
            if (editable.has("packRoot") && editable.has("transactionId") && editable.has("claimId")
                    && packRoot.toString().equals(editable.get("packRoot").getAsString())
                    && token.transactionId().toString().equals(editable.get("transactionId").getAsString())
                    && owner.claimId().toString().equals(editable.get("claimId").getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOnlyOwnerArtifact(Path ownerRoot, Path artifact) throws IOException {
        try (Stream<Path> contents = Files.list(ownerRoot)) {
            List<Path> entries = contents.limit(2).toList();
            return entries.size() == 1 && Objects.equals(entries.getFirst(), artifact);
        }
    }
}

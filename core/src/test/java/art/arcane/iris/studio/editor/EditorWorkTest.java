package art.arcane.iris.studio.editor;

import art.arcane.volmlib.util.editor.EditorTokens;
import art.arcane.volmlib.util.editor.service.EditorError;
import art.arcane.volmlib.util.editor.transport.EditorResponse;
import com.google.gson.JsonObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class EditorWorkTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private EditorBench.Desk desk;
    private EditorWork work;
    private EditorTokens.Token<IrisEditorScope> token;
    private final AtomicInteger runs = new AtomicInteger();
    private final CountDownLatch open = new CountDownLatch(1);

    @Before
    public void prepare() throws IOException {
        desk = new EditorBench.Desk(temporary.getRoot().toPath());
        work = new EditorWork(desk.context);
        token = desk.pair(List.of(), IrisEditorScope.READ);
    }

    private static EditorResponse answered(CompletableFuture<EditorResponse> answer) throws Exception {
        return answer.get(20, TimeUnit.SECONDS);
    }

    private CompletableFuture<EditorResponse> ask(EditorWork.Task task) throws EditorError {
        return work.answer(token, "GET /v1/packs/pine-coast", task).toCompletableFuture();
    }

    private EditorResponse slow(EditorWork.Progress progress) throws IOException {
        runs.incrementAndGet();
        progress.at(3100, 6882);
        try {
            assertTrue(open.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException stopped) {
            throw new IOException(stopped);
        }
        return EditorResponse.json(200, new JsonObject());
    }

    @Test
    public void slowWorkSaysHowFarItIsAndGivesItsResultToTheNextRequest() throws Exception {
        CompletableFuture<EditorResponse> first = ask(this::slow);
        EditorBench.until("the work runs", () -> runs.get() == 1);
        assertFalse(first.isDone());
        desk.timers.removeFirst().run();
        assertEquals(202, answered(first).status());
        assertEquals(EditorBench.fixture("working-progress"), first.join().body().orElseThrow());
        CompletableFuture<EditorResponse> second = ask(this::slow);
        open.countDown();
        assertEquals(200, answered(second).status());
        assertEquals(1, runs.get());
        assertEquals(200, answered(ask(this::slow)).status());
        assertEquals("a result is given out once", 2, runs.get());
    }

    @Test
    public void aRequestFromTheReplyCallbackStartsFreshWork() throws Exception {
        CompletableFuture<EditorResponse> first = ask(this::slow);
        CompletableFuture<EditorResponse> next = first.thenCompose(response -> {
            try {
                return ask(this::slow);
            } catch (EditorError error) {
                throw new CompletionException(error);
            }
        });
        open.countDown();
        assertEquals(200, answered(next).status());
        assertEquals(2, runs.get());
    }

    @Test
    public void aResultNobodyTookStaysForAMinute() throws Exception {
        CompletableFuture<EditorResponse> first = ask(this::slow);
        desk.timers.removeFirst().run();
        assertEquals(202, answered(first).status());
        open.countDown();
        EditorBench.until("the work ends", () -> ended(first));
        desk.clock.pass(EditorWork.KEEP.minusSeconds(1));
        work.sweep();
        assertEquals(200, answered(ask(this::slow)).status());
        assertEquals(1, runs.get());
    }

    // The late result has no listener left, so its end shows in the next answer alone.
    private boolean ended(CompletableFuture<EditorResponse> first) {
        return first.isDone() && open.getCount() == 0;
    }

    @Test
    public void refusalsAndFailuresAreAnswers() throws Exception {
        assertEquals(404, answered(ask(progress -> {
            throw new EditorError(EditorError.Code.NOT_FOUND, "No pack pine-coast.");
        })).status());
        assertEquals(413, answered(ask(progress -> {
            throw new LinkArchive.TooLarge();
        })).status());
        for (RuntimeException failure : List.of(new IllegalStateException("registries are not loaded"), new CompletionException(new IOException("disk gone")))) {
            EditorResponse answer = answered(ask(progress -> {
                throw failure;
            }));
            assertEquals(500, answer.status());
            assertFalse(answer.body().orElseThrow().toString().contains("not loaded"));
        }
        assertTrue(desk.host.warnings.toString(), desk.host.warnings.getLast().contains("disk gone"));
    }

    @Test
    public void aPairingThatEndsMeanwhileGetsNothing() throws Exception {
        CompletableFuture<EditorResponse> answer = ask(this::slow);
        EditorBench.until("the work runs", () -> runs.get() == 1);
        desk.context.tokens().revoke(token.id());
        open.countDown();
        assertEquals(401, answered(answer).status());
        assertEquals(401, answered(ask(this::slow)).status());
        assertEquals(1, runs.get());
    }

    @Test
    public void onlySoMuchWorkRunsAtOnce() throws Exception {
        for (int index = 0; index < EditorWork.LIMIT; index++) {
            work.answer(token, "GET " + index, this::slow);
        }
        EditorError refused = assertThrows(EditorError.class, () -> ask(this::slow));
        assertEquals(EditorError.Code.BUSY, refused.code());
        open.countDown();
    }
}

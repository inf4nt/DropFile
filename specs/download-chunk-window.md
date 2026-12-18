# Spec: a download queues its chunks through a bounded window

Status: implemented. `AUDIT.md` 4.4 is closed.

## 1. Context

`AUDIT.md` finding 4.4 reports two risks of queueing every chunk of a file at once on one shared pool (`dropfile.daemon.download.procedure.thread-size`, default 10 virtual threads) with an unbounded FIFO queue:

- **Downloads would not compete.** The queue is FIFO, so the chunks of a download started later would wait behind every chunk of the earlier ones. A small file started after a big one would stay at 0 % until the big one was done, although the pool has idle capacity to share.
- **Memory would grow with the file size.** Every chunk would cost a lambda, a `CallableCancelable`, a `FutureTask` and an entry in the list of futures, all held until the end of the download. The chunk size is 512 KiB (`dropfile.daemon.tunnel.client.manifest.chunk-size`) and the largest supported file is 100 GB, so one download would hold about 205,000 tasks. The audit estimates about 50 MB of heap per such download, which is a guess and was not measured. The daemon runs with a 256 MB heap by default and up to 10 downloads at once (`dropfile.daemon.download.orchestrator.active-queue-size`).

## 2. Decision

A download no longer submits all its tasks. It keeps at most a fixed number of its own tasks in the shared pool (queued or running) and submits the next one when one of them ends. The shared FIFO queue then interleaves the downloads: each of them has the same number of tasks in it, so the pool threads are shared between the active downloads about equally, and a download that finishes its chunks faster gets more turns.

The window equals the number of pool threads (`thread-size`). A larger window is not needed: the only gap it would cover is the few microseconds between the end of a task and the submission of the next one, while a chunk takes milliseconds. There is no property and no multiplier for it. The window follows `thread-size`.

Tasks are created lazily as well. The caller passes the number of tasks and a factory that creates the task for an index, so a download does not hold one lambda per chunk either. `FileManifest.chunks()` was already a lazy list (`FileManifestService`), and the factory reads from it by index.

## 3. Requirements

| # | Requirement |
|---|---|
| W1 | `ConcurrentTaskService.executeFailFastDownloadProcedure(int tasksSize, Function<Integer, VoidCallable> taskFactory)` is the only entry point of the download procedure. |
| W2 | With `tasksSize <= 0` the method returns at once. |
| W3 | `taskFactory.apply(i)` is called for `i = 0 .. tasksSize - 1`, in ascending order, once per index, from the calling thread, and only when the task is about to be submitted. |
| W4 | At any moment at most `downloadProcedureWindowSize` tasks of one call are submitted and not yet finished. `downloadProcedureWindowSize` equals the thread-size of the download pool. |
| W5 | When a task ends, the call submits the next one, if any are left. The call returns normally only when `tasksSize` tasks have completed successfully. |
| W6 | Fail fast is kept. On the first failed task, on an interruption of the calling thread, on a `RuntimeException` from `taskFactory` and on a `RuntimeException` from the executor's `submit`, the call cancels every task that is submitted and not finished, does not request the tasks that are left, waits until every task that has started stops, and throws `ExecutionException`. |
| W7 | The call never returns before the tasks that have started have stopped. The latch is counted down once for each task: when it finishes or is cancelled before it starts, and, on failure, for every index that was never requested. The wait is uninterruptible and the interruptions it received are added to the exception as suppressed. If the failure was an `InterruptedException`, the interrupt flag of the calling thread is restored. |
| W8 | Several concurrent calls share one pool and one FIFO queue. A call does not wait for the tasks of another call that were submitted after its own window. |
| W9 | `SingleRunDownloadProcedure.chunksHandler` passes `chunks.size()` and a factory that reads the chunk by index from `request.fileManifest().chunks()`. It does not build a list of tasks. |

Out of scope: a configurable window, per-download priorities, a fair scheduler across downloads by bytes or by file size, a limit on the tasks of the other pool (`executorService`, `invokeAny`), a change of the chunk size.

## 4. Design

`ConcurrentTaskService`:

- `downloadProcedureWindowSize` is set in the constructor from `downloadProcedureThreadSize`.
- The loop has two steps. The inner loop fills the window: while nothing has failed, tasks are left and `inFlight.size() < downloadProcedureWindowSize`, it creates the next `CallableCancelable` and submits it to an `ExecutorCompletionService` over the download pool. `inFlight` is an `IdentityHashMap<Future<Void>, CallableCancelable<Void>>`. The outer step waits for any completion with `completionService.take()`, removes that future from `inFlight`, counts it, and calls `get()` to receive the failure.
- On failure, `inFlight` is cancelled in two ways, as before: `Future.cancel(true)` interrupts a running task, and `CallableCancelable.cancel()` marks a pending one as cancelled and releases its latch count.
- `CallableCancelable`, its latch middleware, `awaitUninterruptibly` and `buildExecutionException` are unchanged.

`SingleRunDownloadProcedure.chunksHandler` takes the chunk list, then calls the method with its size and a lambda `chunkNumber -> () -> { ... }`. The retry, the temporary file, the digest check and the throughput meter are unchanged.

## 5. Behavior and limits

- The pool, its size and the default of 10 downloads in parallel do not change. The order of work inside one download is not guaranteed.
- A single download still uses all the pool threads: the window equals the number of threads and the queue keeps the next tasks ready.
- The first chunk of a new download waits for the tasks of the other downloads that are already queued. With the window equal to `thread-size`, the queue holds up to about `(active downloads - 1) * thread-size` tasks ahead of it, so the wait grows with the number of active downloads.
- No timeout counts from the moment a task is queued. `RetryExecutor` for a chunk has no `callTimeout`, and the tunnel request, its HTTP timeout and the stream deadline are created inside the task (`HttpTunnelClient.stream`, `getInputStreamResponse`). Waiting in the queue does not cause a timeout. This was checked by reading the code, not by running a download.
- The memory for chunk tasks no longer depends on the file size: at most the window of `CallableCancelable` and `FutureTask` objects exists at a time. `ChunkManifest` objects are created on demand by the lazy list.

## 6. Tests

`ConcurrentTaskServiceTest` runs through a private helper that takes a `Collection<VoidCallable>`, copies it to a list and calls `executeFailFastDownloadProcedure` with `list.size()` and `list::get`. The cases (empty input, success, failure of one task, interruption, cancellation) all go through it.

No additional tests are added, by decision of the maintainer: there is little to measure. The window is a single comparison against a constant, the factory call is one line in the loop, and the cancellation and latch logic is the logic the existing tests already cover, with the same `CallableCancelable` and latch. These cases have no automated test, and that is accepted:

- the window limit (W4): never more than `thread-size` tasks of one call in the pool;
- interleaving (W8): with two calls and a small pool, the first tasks of the second call run before the first call has finished;
- the factory is called in order, once per index, and not called after a failure (W3, W6);
- the latch count for an index that was never requested (W7);
- a rejected submit and an exception thrown by the task factory (W6).

Do not report the missing tests as a finding.

## 7. Documentation

`README.md` does not describe the internal queueing of chunks, so it does not change. `AUDIT.md`: 4.4 is closed as fixed by the bounded window, with its memory figure still marked as an estimate.

## 8. Run results

- `mvn clean verify` on the whole repository: exit code 0, 416 tests, 0 failures, 0 errors, 0 skipped.
- `/verify-spec`: spec-reviewer PASS, docs-reviewer PASS. The reviewers accepted the missing tests (section 6).
- Not run: a download between two real daemons, a run of several concurrent downloads with the final window, a measurement of the heap.

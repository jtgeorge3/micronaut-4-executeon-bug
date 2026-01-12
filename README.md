# Micronaut 4 @ExecuteOn Bug with Suspend Functions

## Problem Summary

In Micronaut 4.10.6, the `@ExecuteOn` annotation is ignored when applied to suspend functions. This prevents developers from declaratively specifying which thread pool should handle blocking operations in Kotlin coroutines.

## Environment

- **Micronaut**: 4.10.6
- **Kotlin**: 2.1.10
- **Kotlin Coroutines**: 1.10.2
- **Java**: 21 (with virtual threads)
- **Configuration**: `micronaut.server.thread-selection: BLOCKING`

## Quick Reproduction

### 1. Start the server
```bash
./gradlew run
```

### 2. Run automated tests
```bash
python3 test_dispatchers.py
```

The test script requires `aiohttp`:
```bash
pip3 install aiohttp
```

## Key Test Results

### Test 5a: @ExecuteOn is ignored
```bash
curl http://localhost:8080/admin/dispatcher-diagnostics/execute-on-only
```

**Expected**: Thread should be `io-executor-thread-X`
**Actual**: Thread is `default-eventLoopGroup-2-X` (event loop)

The `@ExecuteOn(TaskExecutors.IO)` annotation has no effect.

### Load Test Comparison

The automated test script runs 100 concurrent requests (1000ms blocking each) to three endpoints:

**Test 6 - Suspend WITHOUT @ExecuteOn:**
- Time: ~9000ms
- Threads: 12 event loop threads

**Test 7 - Suspend WITH @ExecuteOn:**
- Time: ~9000ms
- Threads: 12 event loop threads (SAME as Test 6)

**Test 8 - Regular (non-suspend) WITHOUT @ExecuteOn:**
- Time: ~1000ms
- Threads: 100 blocking pool threads
- This demonstrates that developers migrating from Micronaut 3 to 4 may see degraded performance for `suspend` functions, with no way to mitigate other than remove the `suspend` keyword.

## Impact

1. **No declarative thread pool control** - `@ExecuteOn` doesn't work on suspend functions
2. **Event loop blocking risk** - Suspend functions with blocking operations stay on event loop threads
3. **Migration blockers** - Cannot migrate from Micronaut 3's `thread-selection: IO` to Micronaut 4
4**Degraded performance of suspend functions** - When going from Micronaut 3 to 4, if a suspend function eventually makes, for example, a JDBC call, it will block the event loop instead of using the IO (or blocking) pool.

## Root Cause

The `@ExecuteOn` annotation is not properly intercepting suspend function calls. Regular functions correctly use the blocking pool, but suspend functions ignore the annotation and remain on the event loop.

## Configuration

The thread pools themselves work correctly when accessed manually:

```yaml
# application.yml
micronaut:
  executors:
    io:
      type: fixed
      nThreads: 100
    blocking:
      type: fixed
      nThreads: 100
```

Test 2 confirms the IO executor pool is configured correctly: 100 concurrent operations complete in ~57ms using 100 threads when manually injected.

## Test Details

The diagnostic endpoint provides 8 tests:

1. **System configuration** - Environment details
2. **Proper Micronaut IO** - Shows manual injection works (baseline)
3. **Micronaut IO executor** - Confirms thread pool configuration
4. **Suspend without @ExecuteOn** - Thread behavior without annotation
5. **@ExecuteOn only** - Tests if annotation works (it doesn't)
6. **@ExecuteOn + withContext** - Combined behavior
7. **Load test WITHOUT @ExecuteOn** - 100 concurrent suspend requests
8. **Load test WITH @ExecuteOn** - 100 concurrent suspend requests (same result as #6)
9. **Load test regular function** - Proves blocking pool works for non-suspend

### Running Individual Tests

```bash
# Test if @ExecuteOn works
curl http://localhost:8080/admin/dispatcher-diagnostics/execute-on-only

# Compare Dispatchers.IO vs Micronaut IO
curl http://localhost:8080/admin/dispatcher-diagnostics/execute-on-with-dispatchers-io

# System configuration
curl http://localhost:8080/admin/dispatcher-diagnostics/system-config
```

## Expected Behavior

When a suspend function is annotated with `@ExecuteOn(TaskExecutors.IO)`, it should:
1. Execute on threads from the IO executor pool
2. Use the configured `nThreads` count
3. Keep blocking operations off the event loop

## Actual Behavior

Suspend functions with `@ExecuteOn`:
1. Remain on event loop threads (`default-eventLoopGroup-X`)
2. Ignore the annotation completely
3. Behave identically to suspend functions without the annotation
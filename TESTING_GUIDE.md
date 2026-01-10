# Testing Guide for Micronaut Dispatchers.IO Bug

## Quick Start (Automated)

1. **Build and run the application**:
   ```bash
   cd /Users/treygeorge/code/micronaut-coroutines-io-bug
   ./gradlew clean build
   ./gradlew run
   ```

2. **Run the automated test script** (in another terminal):
   ```bash
   python3 test_dispatchers.py
   ```

   That's it! The script will test all endpoints and generate a comprehensive report.

## Quick Start (Manual)

1. **Initialize the project**:
   ```bash
   cd /Users/treygeorge/code/micronaut-coroutines-io-bug
   ./gradlew build
   ```

2. **Run the application**:
   ```bash
   ./gradlew run
   ```

3. **Test the endpoints** (in another terminal):
   ```bash
   # Test 1: Basic dispatcher behavior
   curl http://localhost:8080/admin/dispatcher-diagnostics/suspend-without-execute-on | jq

   # Test 2: Dispatcher identity
   curl http://localhost:8080/admin/dispatcher-diagnostics/dispatcher-info | jq

   # Test 3: Stress test (smoking gun)
   curl http://localhost:8080/admin/dispatcher-diagnostics/stress-io-pool | jq
   ```

## What You'll See

### Test 1: Basic dispatcher behavior
```json
{
  "before_thread": "default-eventLoopGroup-8-3",
  "inside_thread": "DefaultDispatcher-worker-1",
  "inside_thread_type": "WRONG: Using Default dispatcher"
}
```
**Problem**: `withContext(Dispatchers.IO)` switches from Netty's event loop to `DefaultDispatcher-worker-X`, which is the CPU-bound Default dispatcher, not the IO dispatcher.

### Test 2: Dispatcher identity
```json
{
  "io_class": "kotlinx.coroutines.scheduling.DefaultIoScheduler",
  "io_string": "Dispatchers.IO",
  "default_class": "kotlinx.coroutines.scheduling.DefaultScheduler",
  "default_string": "Dispatchers.Default",
  "are_same_instance": "false",
  "problem": "Classes are different but they use the same thread pool"
}
```
**Problem**: Dispatcher objects are correctly instantiated as different classes, but they incorrectly share the same underlying thread pool.

### Test 3: Stress test (THE SMOKING GUN)
```json
{
  "operations": 100,
  "unique_threads": 4,
  "threads": [
    "DefaultDispatcher-worker-1",
    "DefaultDispatcher-worker-2",
    "DefaultDispatcher-worker-3",
    "DefaultDispatcher-worker-4"
  ],
  "expected_threads": "Should be ~64 for Dispatchers.IO",
  "actual_result": "Only 4 threads (CPU cores), proves IO dispatcher is broken",
  "problem_summary": "CONFIRMED BUG: Dispatchers.IO is using Default dispatcher pool"
}
```
**Problem**: 100 concurrent IO operations used only 4 threads. `Dispatchers.IO` should have a default pool of 64 threads. This proves the IO dispatcher is completely broken.

## Expected vs Actual

| Aspect | Expected | Actual |
|--------|----------|--------|
| IO Dispatcher Class | `DefaultIoScheduler` | ✅ `DefaultIoScheduler` |
| Default Dispatcher Class | `DefaultScheduler` | ✅ `DefaultScheduler` |
| IO Thread Pool | Separate pool, ~64 threads | ❌ Shares Default pool |
| IO Thread Names | Separate naming scheme | ❌ `DefaultDispatcher-worker-X` |
| Concurrent IO Operations (100) | ~64 unique threads | ❌ 4 unique threads |

## Where to Report This

### Option 1: Micronaut GitHub
Create an issue at: https://github.com/micronaut-projects/micronaut-core/issues

**Title**: `Dispatchers.IO uses wrong thread pool with thread-selection: BLOCKING in Micronaut 4.10.6`

**Labels**: `type: bug`, `area: kotlin`

Include:
- This reproduction project
- Your diagnostic results
- The README.md from this project

### Option 2: Kotlin Coroutines GitHub (if Micronaut says it's a Kotlin issue)
https://github.com/Kotlin/kotlinx.coroutines/issues

**Title**: `Dispatchers.IO shares thread pool with Dispatchers.Default when used with Micronaut 4 + Java 21 virtual threads`

## Configuration Testing

You can test if the issue is related to `thread-selection: BLOCKING` by modifying `src/main/resources/application.yml`:

### Test A: Remove BLOCKING mode
```yaml
micronaut:
  application:
    name: coroutines-io-bug
  server:
    port: 8080
    # thread-selection: BLOCKING  # Comment this out
```

Run tests again. If this fixes it, the issue is in how Micronaut integrates virtual threads with coroutines.

### Test B: Set IO parallelism explicitly
Add to `Application.kt`:
```kotlin
fun main(args: Array<String>) {
    System.setProperty("kotlinx.coroutines.io.parallelism", "150")
    Micronaut.run(Application::class.java, *args)
}
```

Run tests again. If this fixes it, it's an initialization order issue.

## Additional Debug Information

To see more detailed coroutine logging, add to `logback.xml`:
```xml
<logger name="kotlinx.coroutines" level="DEBUG"/>
```

To verify Java virtual threads are active:
```bash
curl http://localhost:8080/test/basic | jq '.before_thread'
```
Should show `virtual-executor-*` threads if virtual threads are enabled.

## Next Steps

1. ✅ Reproduce the issue (you've done this)
2. ✅ Create minimal reproduction project (done)
3. Test configuration variations (optional, see above)
4. Report to Micronaut team with:
   - This project
   - Your diagnostic results from the main zserver app
   - Link to any related Kotlin Coroutines issues
5. Implement workaround in your main project (see README.md)

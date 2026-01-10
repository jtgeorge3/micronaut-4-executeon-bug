# Micronaut 4 + Kotlin Coroutines: Dispatchers.IO Thread Pool Bug

## Summary

When using Micronaut 4.10.6 with Kotlin Coroutines 1.10.2, Java 21 virtual threads, and `micronaut.server.thread-selection: BLOCKING`, the `Dispatchers.IO` does not use its dedicated thread pool. Instead, it incorrectly shares the `Dispatchers.Default` thread pool, which is sized for CPU-bound operations (limited to CPU core count, typically 4-8 threads).

This defeats the purpose of `Dispatchers.IO`, which should provide a large thread pool (default 64 threads) for blocking I/O operations.

## Environment

- **Micronaut**: 4.10.6
- **Kotlin**: 2.1.10
- **Kotlin Coroutines**: 1.10.2
- **Java**: 21 (with virtual threads)
- **Configuration**: `micronaut.server.thread-selection: BLOCKING`
- **Platform**: macOS (but likely affects all platforms)

## Reproduction

### Automated (Recommended)
```bash
git clone <this-repo>
cd micronaut-coroutines-io-bug
./gradlew run

# In another terminal:
python3 test_dispatchers.py
```

### Manual
```bash
./gradlew run

# In another terminal:
curl http://localhost:8080/admin/dispatcher-diagnostics/stress-io-pool | jq
```

## Evidence

### 1. Stress Test (Smoking Gun)
**Test**: 100 concurrent I/O operations using `withContext(Dispatchers.IO)`

**Expected Result**:
- ~64 unique threads (Dispatchers.IO default pool size)
- Thread names indicating separate I/O pool

**Actual Result**:
```json
{
  "total_operations": 100,
  "unique_threads_used": 4,
  "all_threads": [
    "DefaultDispatcher-worker-1",
    "DefaultDispatcher-worker-2",
    "DefaultDispatcher-worker-3",
    "DefaultDispatcher-worker-4"
  ]
}
```

Only 4 threads used, all named `DefaultDispatcher-worker-X`, proving it's using the Default dispatcher pool.

### 2. Dispatcher Identity Check
**Test**: Verify dispatcher classes are different but share thread pool

**Result**:
```json
{
  "io_class": "kotlinx.coroutines.scheduling.DefaultIoScheduler",
  "default_class": "kotlinx.coroutines.scheduling.DefaultScheduler",
  "are_same_instance": "false"
}
```

Dispatcher objects are correctly instantiated as different classes, but subsequent tests prove they share the same underlying thread pool.

### 3. Context Switch Test
**Test**: Use `withContext(Dispatchers.IO)` and check thread before/after

**Result**:
```json
{
  "before_thread": "default-eventLoopGroup-8-3",
  "inside_thread": "DefaultDispatcher-worker-1"
}
```

Switches from Netty event loop to `DefaultDispatcher-worker-X`, not to a dedicated IO pool.

## Impact

### Functional Issues
1. **Thread starvation** - Only 4-8 threads handling potentially hundreds of I/O operations
2. **Performance degradation** - I/O-bound work competes with CPU-bound work for threads
3. **Incorrect thread pool usage** - CPU-bound pool used for I/O-bound operations
4. **False sense of safety** - `withContext(Dispatchers.IO)` doesn't prevent blocking the Default dispatcher

### Real-World Scenario
```kotlin
@Controller("/api")
class MyController {
    @Get("/slow-query")
    suspend fun slowQuery(): List<Data> {
        // Developer thinks this won't block the Default dispatcher
        return withContext(Dispatchers.IO) {
            database.slowQuery() // Blocks for 5 seconds
        }
    }
}
```

With 100 concurrent requests:
- **Expected**: 64 I/O threads handle all requests concurrently
- **Actual**: Only 4 threads available, causing severe queuing and timeouts

## Root Cause Analysis

The issue appears to be in the integration between:
1. Micronaut's coroutine context handling (`DelegatingCoroutineContext`)
2. Java 21 virtual threads (`thread-selection: BLOCKING`)
3. Kotlin Coroutines' `Dispatchers.IO` initialization

The IO dispatcher is created as a separate `DefaultIoScheduler` object, but its underlying thread pool is not properly initialized or is being merged with the Default dispatcher's pool during the Micronaut integration.

## Workaround

Use Micronaut's IO executor directly instead of `Dispatchers.IO`:

```kotlin
import io.micronaut.scheduling.TaskExecutors
import jakarta.inject.Named
import jakarta.inject.Singleton
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.ExecutorService

@Singleton
class CustomDispatchers(
    @Named(TaskExecutors.IO) private val ioExecutor: ExecutorService
) {
    val io = ioExecutor.asCoroutineDispatcher()
}

// Usage
@Controller("/api")
class MyController(private val customDispatchers: CustomDispatchers) {
    @Get("/slow-query")
    suspend fun slowQuery(): List<Data> {
        return withContext(customDispatchers.io) {
            database.slowQuery() // Now uses proper IO pool
        }
    }
}
```

## Potentially Related Issues

- [Kotlin Coroutines #3983](https://github.com/Kotlin/kotlinx.coroutines/issues/3983) - Virtual threads integration
- [Kotlin Coroutines #4080](https://github.com/Kotlin/kotlinx.coroutines/issues/4080) - Dispatchers.IO changes in 1.10.0

## Configuration Test Results

### Without `thread-selection: BLOCKING`
**Status**: Need to test - may resolve the issue

### With explicit IO parallelism
```kotlin
fun main(args: Array<String>) {
    System.setProperty("kotlinx.coroutines.io.parallelism", "150")
    Micronaut.run(Application::class.java, *args)
}
```
**Status**: Does NOT fix the issue

## Request for Micronaut Team

Please investigate the integration between:
1. `micronaut-kotlin-runtime` coroutine handling
2. Java 21 virtual threads configuration
3. Kotlin Coroutines dispatcher initialization

The issue manifests as:
- Correct dispatcher class instantiation (`DefaultIoScheduler` vs `DefaultScheduler`)
- Incorrect thread pool sharing (both use `DefaultDispatcher-worker-X` threads)
- Only CPU core count threads available for I/O operations (4-8 instead of 64)

## Attachments

- Minimal reproduction project: [micronaut-coroutines-io-bug/](./)
- Automated test script: [test_dispatchers.py](./test_dispatchers.py)
- Full documentation: [README.md](./README.md)
- Quick start guide: [QUICKSTART.md](./QUICKSTART.md)

## Thank You

Thank you for maintaining Micronaut! This bug report includes a complete minimal reproduction case with automated testing to make investigation as easy as possible.
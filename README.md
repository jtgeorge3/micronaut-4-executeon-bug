# Micronaut 4 + Kotlin Coroutines: Dispatchers.IO Bug

## Problem Summary

When using Micronaut 4.10.6 with Kotlin Coroutines 1.10.2 and Java 21 virtual threads, `Dispatchers.IO` does not use its own dedicated thread pool. Instead, it incorrectly shares the `DefaultDispatcher` thread pool, which is sized for CPU-bound work (equal to CPU cores, typically 4-8 threads).

This defeats the purpose of `Dispatchers.IO`, which should provide a large thread pool (default 64 threads) for blocking I/O operations.

## Environment

- **Micronaut**: 4.10.6
- **Kotlin**: 2.1.10
- **Kotlin Coroutines**: 1.10.2
- **Java**: 21 (with virtual threads)
- **Key Configuration**: `micronaut.server.thread-selection: BLOCKING`

## Quick Reproduction (Automated)

**The easiest way to reproduce this bug:**

1. Start the application:
   ```bash
   ./gradlew run
   ```

2. In another terminal, run the automated test script:
   ```bash
   python3 test_dispatchers.py
   ```

The script will test all endpoints and generate a comprehensive report showing the bug.

### Test Script Options

```bash
# Basic usage
python3 test_dispatchers.py

# Test different host/port
python3 test_dispatchers.py --host localhost --port 8080

# Output raw JSON
python3 test_dispatchers.py --json

# Save results to file
python3 test_dispatchers.py --output results.json
```

## Manual Reproduction Steps

1. Clone or create this project
2. Run the application:
   ```bash
   ./gradlew run
   ```
3. Test the endpoints manually:

### Test 1: Basic dispatcher behavior
```bash
curl http://localhost:8080/admin/dispatcher-diagnostics/suspend-without-execute-on
```

**Expected**: `inside_thread` should be something like `DefaultDispatcher-worker-X @coroutine#1` or a dedicated IO pool thread

**Actual**: `inside_thread` is `DefaultDispatcher-worker-X` (same as Default dispatcher)

### Test 2: Dispatcher identity
```bash
curl http://localhost:8080/admin/dispatcher-diagnostics/dispatcher-info
```

Shows that `Dispatchers.IO` and `Dispatchers.Default` are different classes (`DefaultIoScheduler` vs `DefaultScheduler`) but share the same thread pool.

### Test 3: Stress test (proves the bug)
```bash
curl http://localhost:8080/admin/dispatcher-diagnostics/stress-io-pool
```

**Expected**: 100 concurrent IO operations should use ~64 threads

**Actual**: Uses only 4-8 threads (matching CPU core count)

## Example Output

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

## Root Cause

The issue appears to be in how Micronaut's `micronaut-kotlin-runtime` integrates with Kotlin Coroutines when using:
- Java 21 virtual threads
- `thread-selection: BLOCKING` configuration

The `Dispatchers.IO` thread pool is not being properly initialized or is being replaced/merged with the Default dispatcher pool.

## Impact

This bug causes:
1. **Thread starvation** for blocking I/O operations
2. **Performance degradation** - only 4-8 threads handling potentially hundreds of concurrent I/O operations
3. **Incorrect thread pool usage** - CPU-bound pool being used for I/O-bound work
4. **Blocked operations** - `withContext(Dispatchers.IO)` does not prevent blocking the Default dispatcher

## Workarounds

### Workaround 1: Use Micronaut's IO executor directly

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
suspend fun myFunction(customDispatchers: CustomDispatchers) {
    withContext(customDispatchers.io) {
        // Blocking I/O here
    }
}
```

### Workaround 2: Set IO parallelism system property

In your `main` function:

```kotlin
fun main(args: Array<String>) {
    System.setProperty("kotlinx.coroutines.io.parallelism", "150")
    Micronaut.run(Application::class.java, *args)
}
```

**Note**: This workaround does NOT fix the issue in our testing.

### Workaround 3: Change thread-selection mode

Remove or change `thread-selection: BLOCKING` in application.yml. However, this may impact other parts of your application that depend on virtual threads.

## Related Issues

- [Kotlin Coroutines #3983](https://github.com/Kotlin/kotlinx.coroutines/issues/3983) - Virtual threads integration
- [Kotlin Coroutines #4080](https://github.com/Kotlin/kotlinx.coroutines/issues/4080) - Dispatchers.IO changes in 1.10.0

## Request

Please investigate the integration between:
1. Micronaut's coroutine context handling (`DelegatingCoroutineContext`)
2. Java 21 virtual threads (`thread-selection: BLOCKING`)
3. Kotlin Coroutines `Dispatchers.IO` initialization

The dispatcher objects are correctly instantiated (different classes) but share the same underlying thread pool, suggesting an initialization or configuration issue in the integration layer.

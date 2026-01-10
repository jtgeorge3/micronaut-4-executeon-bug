# Quick Start Guide

## Reproduce the Bug in 3 Steps

### 1. Build and start the server
```bash
./gradlew clean build
./gradlew run
```

Wait for the server to start (you'll see "Startup completed").

### 2. Run the automated test script (in a new terminal)
```bash
python3 test_dispatchers.py
```

### 3. Observe the results

You should see output like this:

```
================================================================================
     MICRONAUT DISPATCHERS.IO BUG REPRODUCTION TEST
================================================================================

Testing server: http://localhost:8080/admin/dispatcher-diagnostics
Timestamp: 2026-01-10T...

...

Test 11: Stress test (SMOKING GUN)
-----------------------------------
Endpoint: stress-io-pool
Total operations: 100
Unique threads used: 4
Thread names: DefaultDispatcher-worker-1, DefaultDispatcher-worker-2, ...
Result: ❌ BUG CONFIRMED - Only 4 threads (expected ~64)

THIS IS THE SMOKING GUN:
Dispatchers.IO should use ~64 threads for I/O operations.
Instead, it's using only 4 threads (CPU core count).
This proves Dispatchers.IO is broken and using the Default dispatcher pool.

================================================================================
                 SUMMARY: DISPATCHERS.IO BUG EVIDENCE
================================================================================

Bug Status: CONFIRMED

Key Evidence:
  1. Only 4 threads used for 100 concurrent IO operations
  2. Expected: ~64 threads (Dispatchers.IO default)
  3. Actual: 4 threads (matches CPU core count)
  4. All IO operations use 'DefaultDispatcher-worker-X' threads
```

## What This Proves

1. **Dispatchers.IO is broken** - It's using the Default dispatcher's thread pool
2. **Only 4 threads** for 100 concurrent I/O operations (should be ~64)
3. **Thread pool sharing** - Both IO and Default dispatchers use the same pool
4. **Performance impact** - Thread starvation for blocking I/O operations

## Expected Behavior

When using `withContext(Dispatchers.IO)`, the code should switch to a dedicated I/O thread pool with:
- **Default size**: 64 threads (or `max(64, number of CPU cores)`)
- **Purpose**: Handle blocking I/O operations without blocking the Default dispatcher
- **Thread names**: Should have distinct naming from Default dispatcher threads

## Actual Behavior

Instead, `withContext(Dispatchers.IO)`:
- Uses the **same pool** as `Dispatchers.Default`
- Only **4-8 threads** (matching CPU core count)
- Thread names: `DefaultDispatcher-worker-X` (proving it's the wrong pool)

## Environment

- **Micronaut**: 4.10.6
- **Kotlin**: 2.1.10
- **Kotlin Coroutines**: 1.10.2
- **Java**: 21
- **Config**: `micronaut.server.thread-selection: BLOCKING` (virtual threads)

## Next Steps

1. ✅ You've reproduced the bug
2. Report to Micronaut: https://github.com/micronaut-projects/micronaut-core/issues
3. Use the workaround in your production code (see README.md)

## Manual Testing (Optional)

If you want to test individual endpoints manually:

```bash
# Stress test (the smoking gun)
curl http://localhost:8080/admin/dispatcher-diagnostics/stress-io-pool | jq

# Dispatcher identity
curl http://localhost:8080/admin/dispatcher-diagnostics/dispatcher-info | jq

# All dispatchers test
curl http://localhost:8080/admin/dispatcher-diagnostics/all-dispatchers | jq
```

## Troubleshooting

**Server won't start:**
- Make sure port 8080 is not in use: `lsof -i :8080`
- Check Java version: `java -version` (should be 21+)

**Test script fails:**
- Make sure Python 3 is installed: `python3 --version`
- Check server is running: `curl http://localhost:8080/admin/dispatcher-diagnostics/system-config`

**Tests pass (no bug detected):**
- You may be running a different Micronaut/Kotlin version
- Check `gradle.properties` and `build.gradle.kts` for version numbers
- Try removing `thread-selection: BLOCKING` from `application.yml`

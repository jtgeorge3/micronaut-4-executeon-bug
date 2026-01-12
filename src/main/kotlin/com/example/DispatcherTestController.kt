package com.example

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Named
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import kotlin.system.measureTimeMillis

@Controller("/admin/dispatcher-diagnostics")
class DispatcherDiagnosticsController(
    @Named(TaskExecutors.IO) private val ioExecutor: ExecutorService
) {

    /**
     * Test 1 (BASELINE): Use Micronaut's IO executor directly as a CoroutineDispatcher
     * This shows what the ACTUAL Micronaut IO threads look like
     */
    @Get("/micronaut-io-executor")
    suspend fun micronautIoExecutor(): Map<String, Any> {
        val micronautIoDispatcher = ioExecutor.asCoroutineDispatcher()
        val threadsUsed = mutableSetOf<String>()

        // Run 20 operations on Micronaut's actual IO executor
        repeat(20) {
            withContext(micronautIoDispatcher) {
                threadsUsed.add(Thread.currentThread().name)
                Thread.sleep(10)
            }
        }

        return mapOf(
            "executor_class" to ioExecutor.javaClass.name,
            "executor_string" to ioExecutor.toString(),
            "sample_count" to 20,
            "unique_threads" to threadsUsed.size,
            "thread_names" to threadsUsed.sorted(),
            "note" to "These are Micronaut's actual IO executor threads"
        )
    }

    /**
     * Test 2: Basic suspend function without @ExecuteOn
     * This matches the original issue in PageController
     */
    @Get("/suspend-without-execute-on")
    suspend fun suspendWithoutExecuteOn(): Map<String, String> {
        val beforeThread = Thread.currentThread().name
        val beforeIsVirtual = Thread.currentThread().isVirtual

        val insideResult = withContext(Dispatchers.IO) {
            val insideThread = Thread.currentThread().name
            val insideIsVirtual = Thread.currentThread().isVirtual
            // Use Thread.sleep (blocking) not delay (suspending) to simulate actual blocking I/O
            Thread.sleep(100)
            mapOf(
                "inside_thread" to insideThread,
                "inside_is_virtual" to insideIsVirtual.toString()
            )
        }

        return mapOf(
            "before_thread" to beforeThread,
            "before_is_virtual" to beforeIsVirtual.toString()
        ) + insideResult
    }

    /**
     * Test 3a: Does @ExecuteOn work at all? (without withContext)
     */
    @Get("/execute-on-only")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun executeOnOnly(): Map<String, String> {
        // Don't use withContext - just check if @ExecuteOn puts us on io-executor
        val threadName = Thread.currentThread().name
        val isVirtual = Thread.currentThread().isVirtual
        Thread.sleep(100)

        return mapOf(
            "thread" to threadName,
            "is_virtual" to isVirtual.toString(),
            "note" to "If @ExecuteOn works, should be on io-executor-thread-X"
        )
    }

    /**
     * Test 3b: @ExecuteOn + withContext(Dispatchers.IO)
     */
    @Get("/execute-on-with-dispatcher-io")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun executeOnWithDispatcherIO(): Map<String, String> {
        val beforeThread = Thread.currentThread().name
        val beforeIsVirtual = Thread.currentThread().isVirtual

        val insideResult = withContext(Dispatchers.IO) {
            val insideThread = Thread.currentThread().name
            val insideIsVirtual = Thread.currentThread().isVirtual
            Thread.sleep(100)
            mapOf(
                "inside_thread" to insideThread,
                "inside_is_virtual" to insideIsVirtual.toString()
            )
        }

        return mapOf(
            "before_thread" to beforeThread,
            "before_is_virtual" to beforeIsVirtual.toString(),
            "note" to "Shows if withContext overrides @ExecuteOn"
        ) + insideResult
    }

    /**
     * Test 4: Direct comparison - Default vs IO dispatcher with CONCURRENT async
     * Forces true concurrent execution to engage both dispatchers
     */
    @Get("/direct-comparison")
    suspend fun directComparison(): Map<String, String> {
        val defaultThreads = mutableListOf<String>()
        val ioThreads = mutableListOf<String>()

        coroutineScope {
            // Launch 10 concurrent Default operations
            val defaultJobs = (1..10).map {
                async(Dispatchers.Default) {
                    // Force actual dispatch with CPU work
                    var sum = 0
                    for (i in 1..1000) {
                        sum += i
                    }
                    Thread.currentThread().name
                }
            }

            // Launch 10 concurrent IO operations
            val ioJobs = (1..10).map {
                async(Dispatchers.IO) {
                    Thread.sleep(10)
                    Thread.currentThread().name
                }
            }

            defaultThreads.addAll(defaultJobs.awaitAll().distinct())
            ioThreads.addAll(ioJobs.awaitAll().distinct())
        }

        defaultThreads.sort()
        ioThreads.sort()

        // Check for shared threads
        val sharedCount = defaultThreads.count { ioThreads.contains(it) }

        // Extract the base pattern (e.g., "DefaultDispatcher" from "DefaultDispatcher-worker-1")
        val defaultPattern = defaultThreads.firstOrNull()?.substringBefore("-worker") ?: "unknown"
        val ioPattern = ioThreads.firstOrNull()?.substringBefore("-worker") ?: "unknown"
        val samePool = (defaultPattern == ioPattern && defaultPattern != "unknown")

        return mapOf(
            "default_unique_threads" to defaultThreads.size.toString(),
            "default_samples" to defaultThreads.take(3).joinToString(", "),
            "default_pattern" to defaultPattern,
            "io_unique_threads" to ioThreads.size.toString(),
            "io_samples" to ioThreads.take(3).joinToString(", "),
            "io_pattern" to ioPattern,
            "shared_thread_count" to sharedCount.toString(),
            "same_pool" to samePool.toString(),
            "conclusion" to if (samePool)
                "SAME POOL - Both use $defaultPattern threads"
            else
                "Different pools - Default: $defaultPattern, IO: $ioPattern"
        )
    }

    /**
     * Test 5: Check if kotlinx.coroutines.io.parallelism has any effect
     */
    @Get("/io-parallelism-check")
    suspend fun ioParallelismCheck(): Map<String, Any> {
        val parallelismProperty = System.getProperty("kotlinx.coroutines.io.parallelism")
        val expectedThreads = parallelismProperty?.toIntOrNull() ?: 64 // Default is 64

        val threadsUsed = mutableSetOf<String>()

        // Run 20 operations to sample the thread pool
        repeat(20) {
            withContext(Dispatchers.IO) {
                threadsUsed.add(Thread.currentThread().name)
                Thread.sleep(10)
            }
        }

        return mapOf(
            "io_parallelism_property" to (parallelismProperty ?: "not set"),
            "expected_threads" to expectedThreads,
            "actual_unique_threads" to threadsUsed.size,
            "thread_samples" to threadsUsed.sorted()
        )
    }

    /**
     * Test 6: TRUE CONCURRENT blocking operations test using async
     * Launches 100 operations in parallel to stress test thread pool
     */
    @Get("/stress-io-pool")
    suspend fun stressIoPool(): Map<String, Any> {
        val threadsSeen = mutableSetOf<String>()

        // Measure time and launch 100 TRULY CONCURRENT operations with async
        val timeMs = measureTimeMillis {
            coroutineScope {
                val jobs = (1..100).map {
                    async(Dispatchers.IO) {
                        val threadName = Thread.currentThread().name
                        // Use Thread.sleep (blocking) to simulate real blocking I/O
                        Thread.sleep(50)
                        synchronized(threadsSeen) {
                            threadsSeen.add(threadName)
                        }
                        threadName
                    }
                }
                jobs.awaitAll()
            }
        }

        return mapOf(
            "total_operations" to 100,
            "time_ms" to timeMs.toString(),
            "unique_threads_used" to threadsSeen.size,
            "all_threads" to threadsSeen.sorted().joinToString(", "),
            "expected_min_threads" to "64+",
            "expected_time_with_64_threads" to "~50-100ms",
            "note" to "With only ${threadsSeen.size} threads, operations queue instead of running in parallel"
        )
    }

    /**
     * Test 7: Vanilla Kotlin coroutines behavior (not suspend function)
     * Uses runBlocking to show what normal Kotlin coroutines do
     */
    @Get("/vanilla-kotlin-baseline")
    fun vanillaKotlinBaseline(): Map<String, String> {
        val defaultThreads = mutableListOf<String>()
        val ioThreads = mutableListOf<String>()

        runBlocking {
            // Sample Dispatchers.Default
            repeat(10) {
                withContext(Dispatchers.Default) {
                    val name = Thread.currentThread().name
                    if (!defaultThreads.contains(name)) {
                        defaultThreads.add(name)
                    }
                }
            }

            // Sample Dispatchers.IO
            repeat(10) {
                withContext(Dispatchers.IO) {
                    Thread.sleep(10)
                    val name = Thread.currentThread().name
                    if (!ioThreads.contains(name)) {
                        ioThreads.add(name)
                    }
                }
            }
        }

        defaultThreads.sort()
        ioThreads.sort()

        val defaultPattern = defaultThreads.firstOrNull()?.substringBefore("-worker") ?: "unknown"
        val ioPattern = ioThreads.firstOrNull()?.substringBefore("-worker") ?: "unknown"
        val samePool = (defaultPattern == ioPattern && defaultPattern != "unknown")

        return mapOf(
            "note" to "Vanilla Kotlin (runBlocking, not Micronaut suspend)",
            "default_unique_threads" to defaultThreads.size.toString(),
            "default_samples" to defaultThreads.take(3).joinToString(", "),
            "default_pattern" to defaultPattern,
            "io_unique_threads" to ioThreads.size.toString(),
            "io_samples" to ioThreads.take(3).joinToString(", "),
            "io_pattern" to ioPattern,
            "same_pool" to samePool.toString(),
            "conclusion" to if (samePool)
                "SAME POOL - Both use $defaultPattern"
            else
                "Different pools - Default: $defaultPattern, IO: $ioPattern"
        )
    }

    /**
     * Test 8a: Real-world scenario - suspend function with @ExecuteOn and blocking DB calls
     * This tests if @ExecuteOn can protect against blocking operations in suspend functions
     */
    @Get("/execute-on-suspend-blocking")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun suspendBlocking(): Map<String, String> {
        val threadsSeen = mutableSetOf<String>()
        val startThread = Thread.currentThread().name

        val timeMs = measureTimeMillis {
            coroutineScope {
                val jobs = (1..100).map {
                    async {
                        // Simulating blocking DB call (JDBC, etc.)
                        val threadName = Thread.currentThread().name
                        Thread.sleep(50)
                        synchronized(threadsSeen) {
                            threadsSeen.add(threadName)
                        }
                        threadName
                    }
                }
                jobs.awaitAll()
            }
        }

        val blockedEventLoop = threadsSeen.any { it.contains("eventLoop") }

        return mapOf(
            "note" to "Suspend with @ExecuteOn(IO) + 100 blocking operations",
            "start_thread" to startThread,
            "total_operations" to "100",
            "time_ms" to timeMs.toString(),
            "unique_threads_used" to threadsSeen.size.toString(),
            "thread_pattern" to (threadsSeen.firstOrNull()?.substringBefore("-worker")?.substringBefore("-") ?: "unknown"),
            "blocked_event_loop" to blockedEventLoop.toString(),
            "verdict" to if (blockedEventLoop)
                "DANGER: Event loop blocked despite @ExecuteOn - cannot safely upgrade!"
            else if (startThread.contains("io-executor"))
                "SAFE: @ExecuteOn worked, using IO executor"
            else
                "UNKNOWN: Not on event loop but not on IO executor either"
        )
    }

    /**
     * Test 8b: Same as 8a, but without Async
     */
    @Get("/execute-on-suspend-blocking-no-async")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun suspendBlockingNoAsync(): Map<String, String> {
        val threadsSeen = mutableSetOf<String>()
        val startThread = Thread.currentThread().name

        val timeMs = measureTimeMillis {
            withContext(Dispatchers.IO) {
                repeat(100) {
                    // Simulating blocking DB call (JDBC, etc.)
                    val threadName = Thread.currentThread().name
                    Thread.sleep(50)
                    synchronized(threadsSeen) {
                        threadsSeen.add(threadName)
                    }
                }
            }
        }

        val blockedEventLoop = threadsSeen.any { it.contains("eventLoop") }

        return mapOf(
            "note" to "Suspend with @ExecuteOn(IO) + 100 blocking operations",
            "start_thread" to startThread,
            "total_operations" to "100",
            "time_ms" to timeMs.toString(),
            "unique_threads_used" to threadsSeen.size.toString(),
            "thread_pattern" to (threadsSeen.firstOrNull()?.substringBefore("-worker")?.substringBefore("-") ?: "unknown"),
            "blocked_event_loop" to blockedEventLoop.toString(),
            "verdict" to if (blockedEventLoop)
                "DANGER: Event loop blocked despite @ExecuteOn - cannot safely upgrade!"
            else if (startThread.contains("io-executor"))
                "SAFE: @ExecuteOn worked, using IO executor"
            else
                "UNKNOWN: Not on event loop but not on IO executor either"
        )
    }

    /**
     * Test 8b: Same as 8a, but without suspend
     */
    @Get("/execute-on-blocking")
    @ExecuteOn(TaskExecutors.IO)
    fun nonSuspendBlocking(): Map<String, String> {
        val threadsSeen = mutableSetOf<String>()
        val startThread = Thread.currentThread().name

        val timeMs = measureTimeMillis {
            runBlocking{
                coroutineScope {
                    val jobs = (1..100).map {
                        async {
                            // Simulating blocking DB call (JDBC, etc.)
                            val threadName = Thread.currentThread().name
                            Thread.sleep(50)
                            synchronized(threadsSeen) {
                                threadsSeen.add(threadName)
                            }
                            threadName
                        }
                    }
                    jobs.awaitAll()
                }
            }
        }

        val blockedEventLoop = threadsSeen.any { it.contains("eventLoop") }

        return mapOf(
            "note" to "Suspend with @ExecuteOn(IO) + 100 blocking operations",
            "start_thread" to startThread,
            "total_operations" to "100",
            "time_ms" to timeMs.toString(),
            "unique_threads_used" to threadsSeen.size.toString(),
            "thread_pattern" to (threadsSeen.firstOrNull()?.substringBefore("-worker")?.substringBefore("-") ?: "unknown"),
            "blocked_event_loop" to blockedEventLoop.toString(),
            "verdict" to if (blockedEventLoop)
                "DANGER: Event loop blocked despite @ExecuteOn - cannot safely upgrade!"
            else if (startThread.contains("io-executor"))
                "SAFE: @ExecuteOn worked, using IO executor"
            else
                "UNKNOWN: Not on event loop but not on IO executor either"
        )
    }

    /**
     * Test 9: THE SOLUTION - Using Micronaut's IO executor directly
     * This is what developers SHOULD do but the API doesn't guide them to
     */
    @Get("/proper-micronaut-io")
    suspend fun properMicronautIo(): Map<String, String> {
        val threadsSeen = mutableSetOf<String>()
        val micronautIoDispatcher = ioExecutor.asCoroutineDispatcher()

        val timeMs = measureTimeMillis {
            coroutineScope {
                val jobs = (1..100).map {
                    async(micronautIoDispatcher) {
                        val threadName = Thread.currentThread().name
                        Thread.sleep(50)
                        synchronized(threadsSeen) {
                            threadsSeen.add(threadName)
                        }
                        threadName
                    }
                }
                jobs.awaitAll()
            }
        }

        return mapOf(
            "note" to "Using Micronaut's IO executor explicitly",
            "total_operations" to "100",
            "time_ms" to timeMs.toString(),
            "unique_threads_used" to threadsSeen.size.toString(),
            "thread_pattern" to (threadsSeen.firstOrNull()?.substringBefore("-thread") ?: "unknown"),
            "success" to "Using Micronaut's proper IO thread pool"
        )
    }

    /**
     * Test 10: Vanilla Kotlin stress test (non-suspend, runBlocking)
     * Shows how standard Kotlin handles 100 concurrent blocking operations
     */
    @Get("/vanilla-kotlin-stress")
    fun vanillaKotlinStress(): Map<String, String> {
        val threadsSeen = mutableSetOf<String>()

        val timeMs = measureTimeMillis {
            runBlocking {
                val jobs = (1..100).map {
                    async(Dispatchers.IO) {
                        val threadName = Thread.currentThread().name
                        Thread.sleep(50)
                        synchronized(threadsSeen) {
                            threadsSeen.add(threadName)
                        }
                        threadName
                    }
                }
                jobs.awaitAll()
            }
        }

        return mapOf(
            "note" to "Vanilla Kotlin (runBlocking, not Micronaut suspend)",
            "total_operations" to "100",
            "time_ms" to timeMs.toString(),
            "unique_threads_used" to threadsSeen.size.toString(),
            "all_threads" to threadsSeen.sorted().take(10).joinToString(", "),
            "thread_pattern" to (threadsSeen.firstOrNull()?.substringBefore("-worker") ?: "unknown")
        )
    }

    /**
     * Test 9: System configuration
     */
    @Get("/system-config")
    fun systemConfig(): Map<String, String> {
        return mapOf(
            "java.version" to (System.getProperty("java.version") ?: "unknown"),
            "java.vm.name" to (System.getProperty("java.vm.name") ?: "unknown"),
            "kotlinx.coroutines.io.parallelism" to (System.getProperty("kotlinx.coroutines.io.parallelism") ?: "not set"),
            "kotlinx.coroutines.scheduler.core.pool.size" to (System.getProperty("kotlinx.coroutines.scheduler.core.pool.size") ?: "not set"),
            "available_processors" to Runtime.getRuntime().availableProcessors().toString(),
            "current_thread" to Thread.currentThread().name,
            "current_thread_is_virtual" to Thread.currentThread().isVirtual.toString()
        )
    }
}
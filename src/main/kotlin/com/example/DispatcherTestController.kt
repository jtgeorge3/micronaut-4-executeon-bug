package com.example

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Named
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import kotlin.coroutines.coroutineContext

@Controller("/admin/dispatcher-diagnostics")
class DispatcherDiagnosticsController(
    @Named(TaskExecutors.IO) private val ioExecutor: ExecutorService
) {

    /**
     * Test 1: Basic suspend function without @ExecuteOn
     * This matches the original issue in PageController
     */
    @Get("/suspend-without-execute-on")
    suspend fun suspendWithoutExecuteOn(): Map<String, String> {
        val beforeThread = Thread.currentThread().name
        val beforeIsVirtual = Thread.currentThread().isVirtual

        val insideResult = withContext(Dispatchers.IO) {
            val insideThread = Thread.currentThread().name
            val insideIsVirtual = Thread.currentThread().isVirtual
            Thread.sleep(100) // Blocking call that should be on IO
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
     * Test 2: Suspend function with @ExecuteOn(TaskExecutors.IO)
     */
    @Get("/suspend-with-execute-on-io")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun suspendWithExecuteOnIO(): Map<String, String> {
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
            "before_is_virtual" to beforeIsVirtual.toString()
        ) + insideResult
    }

    /**
     * Test 3: Suspend function with @ExecuteOn(TaskExecutors.BLOCKING)
     */
    @Get("/suspend-with-execute-on-blocking")
    @ExecuteOn(TaskExecutors.BLOCKING)
    suspend fun suspendWithExecuteOnBlocking(): Map<String, String> {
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
            "before_is_virtual" to beforeIsVirtual.toString()
        ) + insideResult
    }

    /**
     * Test 4: Regular (non-suspend) function using runBlocking
     * This matches getPageByIdSync from PageController
     */
    @Get("/sync-with-runblocking")
    fun syncWithRunBlocking(): Map<String, String> {
        val beforeThread = Thread.currentThread().name
        val beforeIsVirtual = Thread.currentThread().isVirtual

        val insideResult = runBlocking {
            withContext(Dispatchers.IO) {
                val insideThread = Thread.currentThread().name
                val insideIsVirtual = Thread.currentThread().isVirtual
                Thread.sleep(100)
                mapOf(
                    "inside_thread" to insideThread,
                    "inside_is_virtual" to insideIsVirtual.toString()
                )
            }
        }

        return mapOf(
            "before_thread" to beforeThread,
            "before_is_virtual" to beforeIsVirtual.toString()
        ) + insideResult
    }

    /**
     * Test 5: Direct comparison - run same operations on Default vs IO
     */
    @Get("/direct-comparison")
    suspend fun directComparison(): Map<String, Any> {
        val defaultThreads = mutableSetOf<String>()
        val ioThreads = mutableSetOf<String>()

        // Sample Dispatchers.Default 10 times
        repeat(10) {
            withContext(Dispatchers.Default) {
                defaultThreads.add(Thread.currentThread().name)
                Thread.sleep(10)
            }
        }

        // Sample Dispatchers.IO 10 times
        repeat(10) {
            withContext(Dispatchers.IO) {
                ioThreads.add(Thread.currentThread().name)
                Thread.sleep(10)
            }
        }

        return mapOf(
            "default_unique_threads" to defaultThreads.size,
            "default_samples" to defaultThreads.sorted(),
            "io_unique_threads" to ioThreads.size,
            "io_samples" to ioThreads.sorted()
        )
    }

    /**
     * Test 6: Check if kotlinx.coroutines.io.parallelism has any effect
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
     * Test 7: Comprehensive test of all dispatchers
     */
    @Get("/all-dispatchers")
    suspend fun allDispatchers(): Map<String, Any> {
        val results = mutableMapOf<String, Any>()

        // Initial state
        results["initial_thread"] = Thread.currentThread().name
        results["initial_is_virtual"] = Thread.currentThread().isVirtual

        // Test Dispatchers.IO
        withContext(Dispatchers.IO) {
            results["io_thread"] = Thread.currentThread().name
            results["io_is_virtual"] = Thread.currentThread().isVirtual
            results["io_dispatcher"] = Dispatchers.IO.toString()
        }

        // Test Dispatchers.Default
        withContext(Dispatchers.Default) {
            results["default_thread"] = Thread.currentThread().name
            results["default_is_virtual"] = Thread.currentThread().isVirtual
            results["default_dispatcher"] = Dispatchers.Default.toString()
        }

        // Test Dispatchers.Unconfined
        withContext(Dispatchers.Unconfined) {
            results["unconfined_thread"] = Thread.currentThread().name
            results["unconfined_is_virtual"] = Thread.currentThread().isVirtual
        }

        // Check system properties
        results["kotlinx_coroutines_io_parallelism"] =
            System.getProperty("kotlinx.coroutines.io.parallelism") ?: "not set"
        results["java_version"] = System.getProperty("java.version") ?: "unknown"

        return results
    }

    /**
     * Test 7: Check coroutine context details
     */
    @Get("/coroutine-context")
    suspend fun coroutineContextTest(): Map<String, String> {
        val beforeContext = coroutineContext.toString()
        val beforeThread = Thread.currentThread().name

        val afterMap = withContext(Dispatchers.IO) {
            val insideContext = coroutineContext.toString()
            val insideThread = Thread.currentThread().name
            val contextChanged = (beforeContext != insideContext)

            mapOf(
                "inside_context" to insideContext,
                "inside_thread" to insideThread,
                "context_changed" to contextChanged.toString()
            )
        }

        return mapOf(
            "before_context" to beforeContext,
            "before_thread" to beforeThread
        ) + afterMap
    }

    /**
     * Test 8: Multiple sequential withContext calls
     */
    @Get("/sequential-switches")
    suspend fun sequentialSwitches(): List<Map<String, String>> {
        val results = mutableListOf<Map<String, String>>()

        results.add(mapOf(
            "step" to "1_initial",
            "thread" to Thread.currentThread().name,
            "is_virtual" to Thread.currentThread().isVirtual.toString()
        ))

        withContext(Dispatchers.IO) {
            results.add(mapOf(
                "step" to "2_io",
                "thread" to Thread.currentThread().name,
                "is_virtual" to Thread.currentThread().isVirtual.toString()
            ))
        }

        withContext(Dispatchers.Default) {
            results.add(mapOf(
                "step" to "3_default",
                "thread" to Thread.currentThread().name,
                "is_virtual" to Thread.currentThread().isVirtual.toString()
            ))
        }

        withContext(Dispatchers.IO) {
            results.add(mapOf(
                "step" to "4_io_again",
                "thread" to Thread.currentThread().name,
                "is_virtual" to Thread.currentThread().isVirtual.toString()
            ))
        }

        return results
    }

    /**
     * Test 9: Check if Dispatchers.IO is backed by virtual threads
     */
    @Get("/io-thread-pool-type")
    suspend fun ioThreadPoolType(): Map<String, Any> {
        val samples = mutableListOf<String>()

        repeat(10) {
            withContext(Dispatchers.IO) {
                samples.add(Thread.currentThread().name)
                Thread.sleep(10)
            }
        }

        val uniqueThreads = samples.distinct()
        val allVirtual = samples.all { threadName ->
            // Try to parse if it's a virtual thread name pattern
            threadName.contains("virtual") || threadName.startsWith("VirtualThread")
        }

        return mapOf(
            "sample_count" to 10,
            "unique_threads" to uniqueThreads.size,
            "thread_names" to uniqueThreads,
            "appears_virtual" to allVirtual
        )
    }

    /**
     * Test 10: System configuration dump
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

    /**
     * Test 11: Heavy parallel IO test to see if we can exhaust the pool
     */
    @Get("/stress-io-pool")
    suspend fun stressIoPool(): Map<String, Any> {
        val threadsSeen = mutableSetOf<String>()
        val results = mutableListOf<Map<String, String>>()

        // Launch 100 concurrent IO operations
        repeat(100) { index ->
            withContext(Dispatchers.IO) {
                val threadName = Thread.currentThread().name
                synchronized(threadsSeen) {
                    threadsSeen.add(threadName)
                }
                if (index < 10) { // Only capture first 10 for display
                    results.add(mapOf(
                        "index" to index.toString(),
                        "thread" to threadName
                    ))
                }
                Thread.sleep(50) // Simulate blocking IO
            }
        }

        return mapOf(
            "total_operations" to 100,
            "unique_threads_used" to threadsSeen.size,
            "all_threads" to threadsSeen.sorted(),
            "first_10_samples" to results,
            "expected_min_threads" to "Should be 64 or more for true IO dispatcher"
        )
    }

    /**
     * Test 12: Use Micronaut's IO executor directly as a CoroutineDispatcher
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
            "sample_count" to 20,
            "unique_threads" to threadsUsed.size,
            "thread_names" to threadsUsed.sorted(),
            "note" to "These are Micronaut's actual IO executor threads"
        )
    }
}
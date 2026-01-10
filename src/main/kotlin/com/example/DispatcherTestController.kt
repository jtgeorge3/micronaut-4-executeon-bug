package com.example

import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.scheduling.TaskExecutors
import io.micronaut.scheduling.annotation.ExecuteOn
import jakarta.inject.Named
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService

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
     * Test 3: Suspend function with @ExecuteOn(TaskExecutors.IO)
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
     * Test 4: Direct comparison - Default vs IO dispatcher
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
     * Test 6: Concurrent blocking operations test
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
     * Test 7: System configuration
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
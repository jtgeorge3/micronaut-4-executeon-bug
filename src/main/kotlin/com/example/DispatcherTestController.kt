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
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import kotlin.system.measureTimeMillis

@Controller("/admin/dispatcher-diagnostics")
class DispatcherDiagnosticsController(
    @Named(TaskExecutors.IO) private val ioExecutor: ExecutorService
) {

    /**
     * Test 1: System configuration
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
     * Test 2 (BASELINE): Manually inject and use Micronaut's IO executor
     * Demonstrates the correct approach for using the IO thread pool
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
     * Test 3 (BASELINE): Inspect Micronaut's IO executor thread pool
     * Shows thread naming and pool size when using the IO executor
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
     * Test 4: Suspend function without @ExecuteOn annotation
     * Shows thread behavior when no explicit executor is specified
     */
    @Get("/suspend-without-execute-on")
    suspend fun suspendWithoutExecuteOn(): Map<String, String> {
        val beforeThread = Thread.currentThread().name
        val beforeIsVirtual = Thread.currentThread().isVirtual

        val insideResult = withContext(ioExecutor.asCoroutineDispatcher()) {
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
     * Test 5a: Suspend function with @ExecuteOn annotation only
     * Tests whether @ExecuteOn moves execution to the IO executor pool
     */
    @Get("/execute-on-only")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun executeOnOnly(): Map<String, String> {
        val threadName = Thread.currentThread().name
        val isVirtual = Thread.currentThread().isVirtual
        Thread.sleep(100)

        return mapOf(
            "thread" to threadName,
            "is_virtual" to isVirtual.toString(),
            "note" to "Expected: io-executor-thread-X"
        )
    }

    /**
     * Test 5b: Suspend function with @ExecuteOn and withContext(Dispatchers.IO)
     * Tests interaction between @ExecuteOn and Kotlin's Dispatchers.IO
     */
    @Get("/execute-on-with-dispatchers-io")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun executeOnWithDispatchersIO(): Map<String, String> {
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
            "note" to "Shows thread pool when combining @ExecuteOn with withContext"
        ) + insideResult
    }

    /**
     * Test 6 (LOAD TEST): Suspend function with blocking operation, no @ExecuteOn
     * Endpoint accepts 100 concurrent requests to test thread pool behavior
     */
    @Get("/load-test-no-execute-on")
    suspend fun loadTestNoExecuteOn(): Map<String, String> {
        val threadName = Thread.currentThread().name
        val isVirtual = Thread.currentThread().isVirtual
        Thread.sleep(1000)

        return mapOf(
            "thread" to threadName,
            "is_virtual" to isVirtual.toString(),
            "blocked_for_ms" to "1000",
            "note" to "Suspend function without @ExecuteOn annotation"
        )
    }

    /**
     * Test 7 (LOAD TEST): Suspend function with blocking operation and @ExecuteOn
     * Endpoint accepts 100 concurrent requests to test @ExecuteOn effectiveness
     */
    @Get("/load-test-with-execute-on")
    @ExecuteOn(TaskExecutors.IO)
    suspend fun loadTestWithExecuteOn(): Map<String, String> {
        val threadName = Thread.currentThread().name
        val isVirtual = Thread.currentThread().isVirtual
        Thread.sleep(1000)

        return mapOf(
            "thread" to threadName,
            "is_virtual" to isVirtual.toString(),
            "blocked_for_ms" to "1000",
            "note" to "Suspend function with @ExecuteOn(TaskExecutors.IO)"
        )
    }

    /**
     * Test 8 (LOAD TEST): Regular function with blocking operation, no @ExecuteOn
     * Tests whether non-suspend functions correctly use the blocking pool
     */
    @Get("/load-test-blocking-endpoint")
    fun loadTestBlockingEndpoint(): Map<String, String> {
        val threadName = Thread.currentThread().name
        val isVirtual = Thread.currentThread().isVirtual
        Thread.sleep(1000)

        return mapOf(
            "thread" to threadName,
            "is_virtual" to isVirtual.toString(),
            "blocked_for_ms" to "1000",
            "note" to "Regular (non-suspend) function without @ExecuteOn"
        )
    }
}

#!/usr/bin/env python3
"""
Test script for Micronaut Dispatchers.IO diagnostics.

This script hits all diagnostic endpoints and generates a report
on Dispatchers.IO behavior in a Micronaut application.

Usage:
    python3 test_dispatchers.py [--host localhost] [--port 8080] [--json]

Options:
    --host    Server hostname (default: localhost)
    --port    Server port (default: 8080)
    --json    Output raw JSON instead of formatted report
"""

import sys
import json
import argparse
import os
from urllib.request import urlopen, Request
from urllib.error import URLError, HTTPError
from datetime import datetime


class Colors:
    """ANSI color codes for terminal output"""
    RED = '\033[91m'
    GREEN = '\033[92m'
    YELLOW = '\033[93m'
    BLUE = '\033[94m'
    MAGENTA = '\033[95m'
    CYAN = '\033[96m'
    BOLD = '\033[1m'
    ENDC = '\033[0m'


def fetch_endpoint(base_url, path):
    """Fetch data from an endpoint and return parsed JSON"""
    url = f"{base_url}{path}"
    try:
        req = Request(url)
        with urlopen(req, timeout=30) as response:
            data = response.read()
            return json.loads(data)
    except HTTPError as e:
        return {"error": f"HTTP {e.code}: {e.reason}"}
    except URLError as e:
        return {"error": f"Connection error: {e.reason}"}
    except Exception as e:
        return {"error": str(e)}


def print_header(text, color=Colors.BLUE):
    """Print a formatted header"""
    print(f"\n{color}{Colors.BOLD}{'=' * 80}{Colors.ENDC}")
    print(f"{color}{Colors.BOLD}{text.center(80)}{Colors.ENDC}")
    print(f"{color}{Colors.BOLD}{'=' * 80}{Colors.ENDC}\n")


def print_subheader(text, color=Colors.CYAN):
    """Print a formatted subheader"""
    print(f"\n{color}{Colors.BOLD}{text}{Colors.ENDC}")
    print(f"{color}{'-' * len(text)}{Colors.ENDC}")


def print_result(label, value, is_error=False):
    """Print a labeled result"""
    color = Colors.RED if is_error else Colors.GREEN
    print(f"{Colors.BOLD}{label}:{Colors.ENDC} {color}{value}{Colors.ENDC}")


def print_json_pretty(data, indent=2):
    """Print JSON data with syntax highlighting"""
    json_str = json.dumps(data, indent=indent)
    print(json_str)


def test_all_endpoints(host, port):
    """Run all diagnostic tests and return results"""
    base_url = f"http://{host}:{port}/admin/dispatcher-diagnostics"

    print_header("MICRONAUT DISPATCHERS.IO DIAGNOSTIC TEST", Colors.MAGENTA)
    print(f"Testing server: {Colors.BOLD}{base_url}{Colors.ENDC}")
    print(f"Timestamp: {datetime.now().isoformat()}\n")

    tests = [
        ("micronaut-io-executor", "Test 1: BASELINE - Micronaut IO executor"),
        ("suspend-without-execute-on", "Test 2: Suspend without @ExecuteOn"),
        ("execute-on-only", "Test 3a: @ExecuteOn(IO) only (no withContext)"),
        ("execute-on-with-dispatcher-io", "Test 3b: @ExecuteOn(IO) + withContext"),
        ("direct-comparison", "Test 4: Default vs IO (concurrent async)"),
        ("io-parallelism-check", "Test 5: IO parallelism property test"),
        ("stress-io-pool", "Test 6: Stress test (Dispatchers.IO)"),
        ("vanilla-kotlin-baseline", "Test 7: BASELINE - Vanilla Kotlin (runBlocking)"),
        ("execute-on-with-blocking", "Test 8a: @ExecuteOn(IO) with blocking operations"),
        ("naive-suspend-blocking", "Test 8b: THE PROBLEM - Naive suspend + blocking"),
        ("proper-micronaut-io", "Test 9: THE SOLUTION - Micronaut IO executor"),
        ("vanilla-kotlin-stress", "Test 10: Vanilla Kotlin stress test"),
        ("system-config", "Test 11: System configuration"),
    ]

    results = {}

    for endpoint, description in tests:
        print_subheader(description)
        print(f"Endpoint: {Colors.CYAN}{endpoint}{Colors.ENDC}")

        data = fetch_endpoint(base_url, f"/{endpoint}")
        results[endpoint] = data

        if "error" in data:
            print_result("Status", f"ERROR - {data['error']}", is_error=True)
            continue

        # Analyze specific tests
        if endpoint == "micronaut-io-executor":
            print_result("Executor class", data.get("executor_class", ""))
            print_result("Sample count", data.get("sample_count", ""))
            print_result("Unique threads", data.get("unique_threads", ""))
            if data.get("thread_names"):
                names = data["thread_names"]
                print_result("Thread names", ", ".join(names[:3]) + ("..." if len(names) > 3 else ""))
            print_result("Note", data.get("note", ""))

        elif endpoint == "suspend-without-execute-on":
            print_result("Before thread", data.get("before_thread", ""))
            print_result("Inside thread", data.get("inside_thread", ""))

        elif endpoint == "execute-on-only":
            print_result("Thread", data.get("thread", ""))
            print_result("Note", data.get("note", ""))

        elif endpoint == "execute-on-with-dispatcher-io":
            print_result("Before thread", data.get("before_thread", ""))
            print_result("Inside thread", data.get("inside_thread", ""))
            print_result("Note", data.get("note", ""))

        elif endpoint == "direct-comparison":
            print_result("Default pattern", data.get("default_pattern", ""))
            print_result("IO pattern", data.get("io_pattern", ""))
            print_result("Same pool", data.get("same_pool", ""))
            print_result("Shared threads", data.get("shared_thread_count", "0"))
            print_result("Conclusion", data.get("conclusion", ""))
            if data.get("default_samples"):
                print_result("Default samples", data["default_samples"])
            if data.get("io_samples"):
                print_result("IO samples", data["io_samples"])

        elif endpoint == "io-parallelism-check":
            print_result("io.parallelism property", data.get("io_parallelism_property", "not set"))
            print_result("Expected threads", data.get("expected_threads", "unknown"))
            print_result("Actual unique threads", data.get("actual_unique_threads", "unknown"))
            if data.get("thread_samples"):
                print_result("Thread samples", ", ".join(data["thread_samples"][:3]) + "...")

        elif endpoint == "stress-io-pool":
            print_result("Total operations", data.get("total_operations", 0))
            print_result("Time (ms)", data.get("time_ms", "unknown"))
            print_result("Unique threads used", data.get("unique_threads_used", 0))
            print_result("Note", data.get("note", ""))
            all_threads = data.get("all_threads", "")
            if all_threads:
                thread_list = all_threads.split(", ")
                print_result("Thread names", ", ".join(thread_list[:3]) + ("..." if len(thread_list) > 3 else ""))

        elif endpoint == "vanilla-kotlin-baseline":
            print_result("Note", data.get("note", ""))
            print_result("Default pattern", data.get("default_pattern", ""))
            print_result("IO pattern", data.get("io_pattern", ""))
            print_result("Same pool", data.get("same_pool", ""))
            print_result("Conclusion", data.get("conclusion", ""))
            if data.get("default_samples"):
                print_result("Default samples", data["default_samples"])
            if data.get("io_samples"):
                print_result("IO samples", data["io_samples"])

        elif endpoint == "execute-on-with-blocking":
            print_result("Note", data.get("note", ""))
            print_result("Start thread", data.get("start_thread", ""))
            print_result("Total operations", data.get("total_operations", 0))
            print_result("Time (ms)", data.get("time_ms", "unknown"))
            print_result("Unique threads used", data.get("unique_threads_used", 0))
            print_result("Blocked event loop?", data.get("blocked_event_loop", ""))
            verdict = data.get("verdict", "")
            if "DANGER" in verdict:
                print_result("VERDICT", verdict, is_error=True)
            elif "SAFE" in verdict:
                print_result("VERDICT", verdict)
            else:
                print_result("VERDICT", verdict)

        elif endpoint == "naive-suspend-blocking":
            print_result("Note", data.get("note", ""))
            print_result("Total operations", data.get("total_operations", 0))
            print_result("Time (ms)", data.get("time_ms", "unknown"))
            print_result("Unique threads used", data.get("unique_threads_used", 0))
            print_result("Thread pattern", data.get("thread_pattern", ""))
            warning = data.get("warning", "")
            if "BLOCKING" in warning:
                print_result("WARNING", warning, is_error=True)
            else:
                print_result("Result", warning)

        elif endpoint == "proper-micronaut-io":
            print_result("Note", data.get("note", ""))
            print_result("Total operations", data.get("total_operations", 0))
            print_result("Time (ms)", data.get("time_ms", "unknown"))
            print_result("Unique threads used", data.get("unique_threads_used", 0))
            print_result("Thread pattern", data.get("thread_pattern", ""))
            print_result("Success", data.get("success", ""))

        elif endpoint == "vanilla-kotlin-stress":
            print_result("Note", data.get("note", ""))
            print_result("Total operations", data.get("total_operations", 0))
            print_result("Time (ms)", data.get("time_ms", "unknown"))
            print_result("Unique threads used", data.get("unique_threads_used", 0))
            print_result("Thread pattern", data.get("thread_pattern", ""))
            if data.get("all_threads"):
                print_result("Thread samples", data["all_threads"])

        else:
            # For other tests, just show the raw data
            print_json_pretty(data)

    return results


def generate_summary(results):
    """Generate a summary of test results"""
    print_header("SUMMARY", Colors.RED)

    # Test 1: Thread names observed
    test1 = results.get("suspend-without-execute-on", {})
    print(f"{Colors.BOLD}withContext(Dispatchers.IO) thread name:{Colors.ENDC}")
    print(f"  {test1.get('inside_thread', 'unknown')}")

    # Test 3a: Does @ExecuteOn work?
    test3a = results.get("execute-on-only", {})
    if test3a:
        print(f"\n{Colors.BOLD}@ExecuteOn(IO) without withContext:{Colors.ENDC}")
        print(f"  Thread: {test3a.get('thread', 'unknown')}")

    # Test 3b: @ExecuteOn + withContext
    test3b = results.get("execute-on-with-dispatcher-io", {})
    if test3b:
        print(f"\n{Colors.BOLD}@ExecuteOn(IO) + withContext(Dispatchers.IO):{Colors.ENDC}")
        print(f"  Before: {test3b.get('before_thread', 'unknown')}")
        print(f"  Inside: {test3b.get('inside_thread', 'unknown')}")

    # Test 4: Direct comparison
    comparison = results.get("direct-comparison", {})
    if comparison:
        print(f"\n{Colors.BOLD}Direct comparison (10 operations each):{Colors.ENDC}")
        print(f"  Default pattern: {comparison.get('default_pattern', 'unknown')}")
        print(f"  IO pattern: {comparison.get('io_pattern', 'unknown')}")
        print(f"  Same pool: {comparison.get('same_pool', 'unknown')}")
        shared_count = comparison.get("shared_thread_count", "0")
        if int(shared_count) > 0:
            print(f"  Shared threads: {shared_count} threads overlap")
        print(f"  Conclusion: {comparison.get('conclusion', 'unknown')}")

    # Test 4: IO parallelism check
    parallelism_check = results.get("io-parallelism-check", {})
    if parallelism_check:
        print(f"\n{Colors.BOLD}IO parallelism configuration:{Colors.ENDC}")
        print(f"  Property value: {parallelism_check.get('io_parallelism_property', 'not set')}")
        print(f"  Expected threads: {parallelism_check.get('expected_threads', 'unknown')}")
        print(f"  Actual threads: {parallelism_check.get('actual_unique_threads', 'unknown')}")

    # Test 6: Micronaut stress test results
    stress_test = results.get("stress-io-pool", {})
    print(f"\n{Colors.BOLD}Micronaut Stress Test (100 concurrent operations with async):{Colors.ENDC}")
    print(f"  Time: {stress_test.get('time_ms', 'unknown')} ms")
    print(f"  Unique threads: {stress_test.get('unique_threads_used', 'unknown')}")
    all_threads = stress_test.get("all_threads", "")
    if all_threads:
        thread_list = all_threads.split(", ")
        print(f"  Thread names: {', '.join(thread_list[:3])}...")

    # Test 8: Vanilla Kotlin stress test results
    vanilla_stress = results.get("vanilla-kotlin-stress", {})
    if vanilla_stress:
        print(f"\n{Colors.BOLD}Vanilla Kotlin Stress Test (100 concurrent operations with async):{Colors.ENDC}")
        print(f"  Time: {vanilla_stress.get('time_ms', 'unknown')} ms")
        print(f"  Unique threads: {vanilla_stress.get('unique_threads_used', 'unknown')}")
        print(f"  Thread pattern: {vanilla_stress.get('thread_pattern', 'unknown')}")

    # Baseline: Micronaut IO executor
    micronaut_io = results.get("micronaut-io-executor", {})
    if micronaut_io:
        mn_threads = micronaut_io.get("thread_names", [])
        print(f"\n{Colors.BOLD}BASELINE - Micronaut IO executor (20 operations):{Colors.ENDC}")
        print(f"  Executor class: {micronaut_io.get('executor_class', 'unknown')}")
        print(f"  Unique threads: {micronaut_io.get('unique_threads', 'unknown')}")
        if mn_threads:
            print(f"  Thread names: {', '.join(mn_threads[:3])}...")

    # Baseline: Vanilla Kotlin
    vanilla = results.get("vanilla-kotlin-baseline", {})
    if vanilla:
        print(f"\n{Colors.BOLD}BASELINE - Vanilla Kotlin (runBlocking):{Colors.ENDC}")
        print(f"  Default pattern: {vanilla.get('default_pattern', 'unknown')}")
        print(f"  IO pattern: {vanilla.get('io_pattern', 'unknown')}")
        print(f"  Conclusion: {vanilla.get('conclusion', 'unknown')}")

    # Configuration
    all_dispatchers = results.get("all-dispatchers", {})
    system_config = results.get("system-config", {})
    system_cpu_cores = os.cpu_count() or "unknown"
    jvm_cpu_cores = system_config.get('available_processors', 'unknown')

    print(f"\n{Colors.BOLD}Configuration:{Colors.ENDC}")
    print(f"  Java version: {all_dispatchers.get('java_version', system_config.get('java.version', 'unknown'))}")
    print(f"  System CPU cores: {system_cpu_cores}")
    print(f"  JVM available processors: {jvm_cpu_cores}")
    print(f"  IO parallelism: {all_dispatchers.get('kotlinx_coroutines_io_parallelism', 'not set')}")

    print()


def main():
    parser = argparse.ArgumentParser(
        description="Test Micronaut Dispatchers.IO behavior",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__
    )
    parser.add_argument("--host", default="localhost", help="Server hostname (default: localhost)")
    parser.add_argument("--port", type=int, default=8080, help="Server port (default: 8080)")
    parser.add_argument("--json", action="store_true", help="Output raw JSON instead of formatted report")
    parser.add_argument("--output", help="Save results to file (JSON format)")

    args = parser.parse_args()

    try:
        results = test_all_endpoints(args.host, args.port)

        if args.json:
            print(json.dumps(results, indent=2))
        else:
            generate_summary(results)

        if args.output:
            with open(args.output, 'w') as f:
                json.dump({
                    "timestamp": datetime.now().isoformat(),
                    "host": args.host,
                    "port": args.port,
                    "results": results
                }, f, indent=2)
            print(f"\n{Colors.GREEN}Results saved to: {args.output}{Colors.ENDC}")

        return 0

    except KeyboardInterrupt:
        print(f"\n\n{Colors.YELLOW}Test interrupted by user{Colors.ENDC}")
        return 130
    except Exception as e:
        print(f"\n{Colors.RED}Error: {e}{Colors.ENDC}", file=sys.stderr)
        import traceback
        traceback.print_exc()
        return 1


if __name__ == "__main__":
    sys.exit(main())

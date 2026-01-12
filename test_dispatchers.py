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
import asyncio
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


async def fetch_endpoint_async(session, url):
    """Fetch data from an endpoint asynchronously"""
    try:
        import aiohttp
        async with session.get(url, timeout=aiohttp.ClientTimeout(total=30)) as response:
            data = await response.text()
            return json.loads(data)
    except Exception as e:
        return {"error": str(e), "error_type": type(e).__name__}


async def load_test(base_url, endpoint, num_requests=100):
    """Run a load test with concurrent async requests"""
    try:
        import aiohttp
    except ImportError:
        print(f"{Colors.RED}Error: aiohttp not installed. Install with: pip3 install aiohttp{Colors.ENDC}")
        return {
            "error": "aiohttp not installed",
            "note": "Run: pip3 install aiohttp"
        }

    url = f"{base_url}{endpoint}"
    start_time = datetime.now()

    async with aiohttp.ClientSession() as session:
        tasks = [fetch_endpoint_async(session, url) for _ in range(num_requests)]
        results = await asyncio.gather(*tasks)

    end_time = datetime.now()
    elapsed_ms = (end_time - start_time).total_seconds() * 1000

    # Analyze results
    threads_seen = set()
    errors = 0
    error_samples = []
    for result in results:
        if "error" in result:
            errors += 1
            if len(error_samples) < 3:
                error_samples.append({
                    "type": result.get("error_type", "unknown"),
                    "message": result.get("error", "")[:100]
                })
        elif "thread" in result:
            threads_seen.add(result["thread"])

    return {
        "total_requests": num_requests,
        "errors": errors,
        "successful_requests": num_requests - errors,
        "elapsed_ms": elapsed_ms,
        "threads_used": len(threads_seen),
        "thread_samples": sorted(list(threads_seen))[:5],
        "error_samples": error_samples,
        "expected_time_if_parallel": "~1000ms (all requests run concurrently)",
        "expected_time_if_blocked": f"~{num_requests * 1000}ms (requests queue sequentially)"
    }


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


def test_diagnostic_endpoints(host, port):
    """Run diagnostic tests (non-load tests)"""
    base_url = f"http://{host}:{port}/admin/dispatcher-diagnostics"

    print_header("MICRONAUT DISPATCHERS.IO DIAGNOSTIC TEST", Colors.MAGENTA)
    print(f"Testing server: {Colors.BOLD}{base_url}{Colors.ENDC}")
    print(f"Timestamp: {datetime.now().isoformat()}\n")

    tests = [
        ("system-config", "Test 1: System configuration"),
        ("proper-micronaut-io", "Test 2 (BASELINE): Proper Micronaut IO usage"),
        ("micronaut-io-executor", "Test 3 (BASELINE): Micronaut IO executor details"),
        ("suspend-without-execute-on", "Test 4: Suspend without @ExecuteOn"),
        ("execute-on-only", "Test 5a: @ExecuteOn only (no withContext)"),
        ("execute-on-with-dispatchers-io", "Test 5b: @ExecuteOn + withContext"),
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

        # Test 1: System config
        if endpoint == "system-config":
            print_json_pretty(data)

        # Test 2: Proper Micronaut IO
        elif endpoint == "proper-micronaut-io":
            print_result("Note", data.get("note", ""))
            print_result("Total operations", data.get("total_operations", ""))
            print_result("Time (ms)", data.get("time_ms", ""))
            print_result("Unique threads", data.get("unique_threads_used", ""))
            print_result("Thread pattern", data.get("thread_pattern", ""))
            print_result("Success", data.get("success", ""))

        # Test 3: Micronaut IO executor
        elif endpoint == "micronaut-io-executor":
            print_result("Executor class", data.get("executor_class", ""))
            print_result("Sample count", data.get("sample_count", ""))
            print_result("Unique threads", data.get("unique_threads", ""))
            if data.get("thread_names"):
                names = data["thread_names"]
                print_result("Thread names", ", ".join(names[:3]) + ("..." if len(names) > 3 else ""))
            print_result("Note", data.get("note", ""))

        # Test 4: Suspend without @ExecuteOn
        elif endpoint == "suspend-without-execute-on":
            print_result("Before thread", data.get("before_thread", ""))
            print_result("Inside thread", data.get("inside_thread", ""))

        # Test 5a: @ExecuteOn only
        elif endpoint == "execute-on-only":
            print_result("Thread", data.get("thread", ""))
            print_result("Note", data.get("note", ""))

        # Test 5b: @ExecuteOn + withContext
        elif endpoint == "execute-on-with-dispatchers-io":
            print_result("Before thread", data.get("before_thread", ""))
            print_result("Inside thread", data.get("inside_thread", ""))
            print_result("Note", data.get("note", ""))

        else:
            print_json_pretty(data)

    return results


async def test_load_endpoints(host, port):
    """Run load tests"""
    base_url = f"http://{host}:{port}/admin/dispatcher-diagnostics"

    print_header("LOAD TEST - Event Loop Blocking Detection", Colors.YELLOW)
    print(f"Testing with 100 concurrent async requests...")
    print(f"Each request blocks for 1000ms (Thread.sleep)")
    print(f"If parallel: ~1000ms total")
    print(f"If blocked/queued: ~100000ms total\n")

    load_tests = [
        ("load-test-no-execute-on", "Test 6 (LOAD TEST): suspend WITHOUT @ExecuteOn"),
        ("load-test-with-execute-on", "Test 7 (LOAD TEST): suspend WITH @ExecuteOn"),
        ("load-test-blocking-endpoint", "Test 8 (LOAD TEST): NON-suspend, NO @ExecuteOn (blocking pool)"),
    ]

    results = {}

    for endpoint, description in load_tests:
        print_subheader(description)
        print(f"Endpoint: {Colors.CYAN}{endpoint}{Colors.ENDC}")
        print(f"Running 100 concurrent async requests...")

        data = await load_test(base_url, f"/{endpoint}", num_requests=100)
        results[endpoint] = data

        if "error" in data:
            print_result("Status", f"ERROR - {data['error']}", is_error=True)
            print_result("Note", data.get("note", ""), is_error=True)
            continue

        total = data.get("total_requests", 0)
        elapsed = data.get("elapsed_ms", 0)
        threads = data.get("threads_used", 0)
        errors = data.get("errors", 0)

        print_result("Total requests", total)
        print_result("Successful", data.get("successful_requests", 0))
        if errors > 0:
            print_result("Errors", errors, is_error=True)
            error_samples = data.get("error_samples", [])
            if error_samples:
                print(f"\n{Colors.YELLOW}Error samples:{Colors.ENDC}")
                for i, err in enumerate(error_samples, 1):
                    print(f"  {i}. {err['type']}: {err['message']}")
        else:
            print_result("Errors", errors)
        print_result("Elapsed time (ms)", f"{elapsed:.1f}")
        print_result("Unique threads", threads)

        if data.get("thread_samples"):
            print_result("Thread samples", ", ".join(data["thread_samples"]))

        # Analysis
        if elapsed < 2000:
            print_result("VERDICT", f"PARALLEL - All requests ran concurrently ({elapsed:.0f}ms)", is_error=False)
        elif elapsed > 50000:
            print_result("VERDICT", f"BLOCKED - Requests queued sequentially ({elapsed:.0f}ms)", is_error=True)
        else:
            print_result("VERDICT", f"PARTIALLY PARALLEL - Some queuing occurred ({elapsed:.0f}ms)", is_error=False)

    return results


def generate_summary(diagnostic_results, load_results):
    """Generate a summary of test results"""
    print_header("SUMMARY", Colors.MAGENTA)

    # Configuration
    system_config = diagnostic_results.get("system-config", {})
    system_cpu_cores = os.cpu_count() or "unknown"
    jvm_cpu_cores = system_config.get('available_processors', 'unknown')

    print(f"{Colors.BOLD}Test 1 - System Configuration:{Colors.ENDC}")
    print(f"  Java version: {system_config.get('java.version', 'unknown')}")
    print(f"  System CPU cores: {system_cpu_cores}")
    print(f"  JVM available processors: {jvm_cpu_cores}")

    # Baseline results
    test2 = diagnostic_results.get("proper-micronaut-io", {})
    print(f"\n{Colors.BOLD}Test 2 - Proper Micronaut IO (100 concurrent ops):{Colors.ENDC}")
    print(f"  Time: {test2.get('time_ms', 'unknown')} ms")
    print(f"  Threads: {test2.get('unique_threads_used', 'unknown')}")
    print(f"  Pattern: {test2.get('thread_pattern', 'unknown')}")

    test3 = diagnostic_results.get("micronaut-io-executor", {})
    print(f"\n{Colors.BOLD}Test 3 - Micronaut IO executor threads:{Colors.ENDC}")
    print(f"  Class: {test3.get('executor_class', 'unknown')}")
    print(f"  Unique threads: {test3.get('unique_threads', 'unknown')}")

    # @ExecuteOn tests
    test5a = diagnostic_results.get("execute-on-only", {})
    if test5a:
        print(f"\n{Colors.BOLD}Test 5a - @ExecuteOn only:{Colors.ENDC}")
        print(f"  Thread: {test5a.get('thread', 'unknown')}")
        thread = test5a.get('thread', '')
        if 'io-executor' in thread:
            print(f"  {Colors.GREEN}✓ @ExecuteOn works - on IO executor{Colors.ENDC}")
        elif 'eventLoop' in thread:
            print(f"  {Colors.RED}✗ @ExecuteOn IGNORED - still on event loop{Colors.ENDC}")
        else:
            print(f"  {Colors.YELLOW}? @ExecuteOn unclear - on {thread}{Colors.ENDC}")

    # Load test results
    test6 = load_results.get("load-test-no-execute-on", {})
    test7 = load_results.get("load-test-with-execute-on", {})
    test8 = load_results.get("load-test-blocking-endpoint", {})

    print(f"\n{Colors.BOLD}Load Test Results (100 concurrent requests, 1000ms blocking each):{Colors.ENDC}")

    if test6:
        elapsed6 = test6.get('elapsed_ms', 0)
        print(f"\n  Test 6 - suspend WITHOUT @ExecuteOn:")
        print(f"    Time: {elapsed6:.0f}ms")
        print(f"    Threads: {test6.get('threads_used', 'unknown')}")
        if test6.get('thread_samples'):
            print(f"    Thread sample: {test6['thread_samples'][0] if test6['thread_samples'] else 'unknown'}")
        if elapsed6 < 2000:
            print(f"    {Colors.GREEN}✓ PARALLEL - No event loop blocking{Colors.ENDC}")
        elif elapsed6 > 50000:
            print(f"    {Colors.RED}✗ BLOCKED - Event loop is blocked!{Colors.ENDC}")
        else:
            print(f"    {Colors.YELLOW}⚠ PARTIAL - Some queuing{Colors.ENDC}")

    if test7:
        elapsed7 = test7.get('elapsed_ms', 0)
        print(f"\n  Test 7 - suspend WITH @ExecuteOn:")
        print(f"    Time: {elapsed7:.0f}ms")
        print(f"    Threads: {test7.get('threads_used', 'unknown')}")
        if test7.get('thread_samples'):
            print(f"    Thread sample: {test7['thread_samples'][0] if test7['thread_samples'] else 'unknown'}")
        if elapsed7 < 2000:
            print(f"    {Colors.GREEN}✓ PARALLEL - Protected from blocking{Colors.ENDC}")
        elif elapsed7 > 50000:
            print(f"    {Colors.RED}✗ BLOCKED - @ExecuteOn didn't protect!{Colors.ENDC}")
        else:
            print(f"    {Colors.YELLOW}⚠ PARTIAL - Some queuing{Colors.ENDC}")

    if test8:
        elapsed8 = test8.get('elapsed_ms', 0)
        print(f"\n  Test 8 - NON-suspend, NO @ExecuteOn (blocking pool):")
        print(f"    Time: {elapsed8:.0f}ms")
        print(f"    Threads: {test8.get('threads_used', 'unknown')}")
        if test8.get('thread_samples'):
            print(f"    Thread sample: {test8['thread_samples'][0] if test8['thread_samples'] else 'unknown'}")
        if elapsed8 < 2000:
            print(f"    {Colors.GREEN}✓ PARALLEL - Blocking pool works correctly{Colors.ENDC}")
        elif elapsed8 > 50000:
            print(f"    {Colors.RED}✗ BLOCKED - Blocking pool exhausted!{Colors.ENDC}")
        else:
            print(f"    {Colors.YELLOW}⚠ PARTIAL - Some queuing in blocking pool{Colors.ENDC}")

    print()


async def main_async(args):
    """Async main function"""
    # Run diagnostic tests
    diagnostic_results = test_diagnostic_endpoints(args.host, args.port)

    # Run load tests
    load_results = await test_load_endpoints(args.host, args.port)

    if args.json:
        print(json.dumps({
            "diagnostic": diagnostic_results,
            "load": load_results
        }, indent=2))
    else:
        generate_summary(diagnostic_results, load_results)

    if args.output:
        with open(args.output, 'w') as f:
            json.dump({
                "timestamp": datetime.now().isoformat(),
                "host": args.host,
                "port": args.port,
                "diagnostic_results": diagnostic_results,
                "load_results": load_results
            }, f, indent=2)
        print(f"\n{Colors.GREEN}Results saved to: {args.output}{Colors.ENDC}")

    return 0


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
        return asyncio.run(main_async(args))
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

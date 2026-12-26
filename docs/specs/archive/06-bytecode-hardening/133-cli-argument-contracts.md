<!-- In-process argument handling and help after the CLI visibility change. -->
# CLI argument and output contracts

Follow [Spec 104](104-cli-mutation-visibility.md) through the existing CLI
runner. Use separate output streams and leave the process adapter untouched.

- Distinguish empty invocations, missing selectors, unknown names and unknown
  flags. Help must identify the available inputs, switches and benchmark names.
- Reject conflicting selectors and distinguish missing values from invalid
  numbers. Validate bytecode options before loading classes. Default bytecode
  output must include Markdown artifact evidence.
- Report generator usage for missing templates and unsupported flags. Validate
  numeric bounds before template lookup. Preserve a 64-bit seed, requested
  count, thread and step limits, and the oracle's truncation verdict in JSON.

The [starting census](../../../measurements/133-cli-argument-contracts.md)
separates candidates for these assertions from measured detections. Keep the
existing subprocess checks for process exit behavior.

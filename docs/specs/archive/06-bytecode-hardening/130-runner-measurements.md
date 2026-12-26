<!-- Group 7 follow-up for source cutoff history and runner heap reporting. -->
# Runner heap measurements and cutoff history

Close the 17 open runner cases from [Spec 128](128-runner-evidence.md).
Keep public entry points, stream compatibility, resource limits and
mutation settings unchanged.

- Request collection before sampling. On both completion and interruption,
  report the increase in used heap, clamped at zero. Use controlled readings
  to test both directions without relying on JVM collection timing.
- Across iterative bounds, retain the first source witness for each distinct
  cutoff in discovery order. On interruption, preserve active-pass traces
  and append earlier witnesses only for cutoffs absent from the active pass.

Compare scoped PIT on the merged parent and candidate. Check inherited
detections and distinguish replacement operations from retired cases in the
[measurements](../../../measurements/130-runner-measurements.md).

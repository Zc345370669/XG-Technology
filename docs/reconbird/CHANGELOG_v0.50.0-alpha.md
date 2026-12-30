# AR Recon Bird v0.50.0-alpha

Baseline: v0.49.0-alpha source. Server-side bounded patrol detour planning.

- New PatrolDetourPlanner: loaded-chunk-only swept AABB sampling; attempts elevated and lateral intermediate points.
- PatrolReturnModule: transient detour state, arrival handling, periodic leg revalidation, hold/retry and pause on repeated failure.
- Does not replace user waypoints or change network payloads; no global A* search.
- Safety limits: 96-block maximum leg, bounded samples, and loaded chunk checks. Long corridors are UNKNOWN and will pause instead of being treated as safe. Avoidance is not guaranteed in dynamic environments.
- Source-only change. No Gradle build, NeoForge compile, runtime test or new JAR performed.

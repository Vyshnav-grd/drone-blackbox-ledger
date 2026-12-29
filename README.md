# Spatial-temporal ledger (core prototype)

JDK 21. From this folder:

    mvn test
    java -cp target/classes ledger.Server      # then open http://localhost:8080
    java -Xmx256m -cp target/classes ledger.LoadTest

The viewer loads Three.js from a CDN, uses HTTP (no WebSocket) and shows the latest run.

## Threat model and edge cases
| Case | Result |
|---|---|
| Forged or altered report | BAD_SIGNATURE |
| Signed but impossible jump | IMPOSSIBLE_MOVE |
| Bodies overlap beyond sensor error | COLLISION (logged as evidence) |
| Overlap within sensor error | NEAR_MISS (logged, flagged) |
| Edited or truncated log | verify() is false against the anchored head |
| Jitter within error bounds | accepted |
| Out of order within lateness window | reordered, accepted |
| Later than the window | TOO_LATE (not logged) |
| Vertical or time separation | accepted |

## Not covered
- A signed but false position that is kinematically plausible (needs radar or peer observations).
- A compromised agent key; a first report at a false location.
- Log rotation and checkpoints (recovery replays the whole log).
- An anchored head check at startup: call verify() first to detect whole records cut from the end.

## JVM flags (starting point, measure before tuning)
`-XX:+UseZGC -XX:+ZGenerational -Xms2g -Xmx2g`

## Credits
Concept and requirements: me. Code and tests: written with Claude (AI).

## Known issues
- Only the second drone in a collision is flagged.
- A false first position is accepted and can get the drone's later real reports rejected.
- The log's final hash is not saved outside the server automatically.
- About 1,400 reports/second on one core: too slow for 200 drones at 10 Hz on that hardware.
- Not tested on real drone data.

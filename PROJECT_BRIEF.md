# Project brief (paste into Gemini)

I want to understand and improve my project. I supplied the idea and requirements; Claude (AI) wrote the code. I am new to coding, so explain simply.

**Idea:** a flight recorder for drones. It records where each drone was (x, y, z) and when (t), flags collisions and impossible jumps, and reveals later edits. "4D" means 3D space plus time.

**How it works (Java 21, single machine):**
1. Each drone signs its position report (Ed25519).
2. Reports wait 500 ms so late ones can be put in order.
3. Checks: replay, broken link, top speed 30 m/s, closest approach between drones.
4. Each result goes to an append-only file, chained with SHA-256.
5. Restart replays the file. A browser page (Three.js) shows the flights with a time slider.

**Limits:** not a distributed blockchain (no consensus, no mining). A believable false position passes. Only the second drone in a collision is flagged. The final hash is not yet saved outside the server automatically. About 1,400 reports/second on one core. Not tested on real drones.

**Ask me one question at a time to check I understand it, then suggest the next improvement.**

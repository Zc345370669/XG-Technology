# AR Recon Bird v0.48.0-alpha

Base: v0.47.0-alpha.

- Bounded client-side sampling of each complete patrol segment at roughly two-block horizontal intervals (up to 96 samples per segment).
- Unknown/unloaded chunks flagged separately; never force-load chunks.
- Unsafe segments shown in amber; unknown in purple.
- Raised candidate route rendered as dashed cyan line, preview only; does not change server route or guarantee collision avoidance.
- Route risk and unknown counts in patrol panel.

No Gradle build, NeoForge runtime validation or Minecraft gameplay testing was performed. No JAR was generated. The heightmap cannot detect all overhead or lateral obstacles.

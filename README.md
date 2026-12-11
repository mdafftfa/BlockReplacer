# BlockReplacer

A lightweight **PowerNukkitX 3.x** plugin for Minecraft: Bedrock Edition that scans registered chunks from a LevelDB world and replaces blocks gradually per tick to avoid `OutOfMemoryError` on large worlds.

## Features

- **LevelDB Chunk Discovery:** Scans LevelDB keys (`0x2F`, `0x2C`, `0x76`) and active memory chunks to collect unique `(chunkX, chunkZ)` coordinates without loading all chunks at once.
- **Gradual Per-Tick Execution:** Processes a small batch of chunks per server tick (`chunksPerTick = 5`) to keep server ticks stable.
- **Periodic Saving & Chunk Unloading:** Saves level data periodically (`saveIntervalChunks = 100`) and unloads unused unmodified chunks to keep JVM heap usage predictable on large worlds (100k+ chunks).
- **Dynamic Database Handle Lookup:** Uses reflection with safe collection guards to locate the underlying database iterator across `LevelDBProvider` implementations.

## Command & Permission

- **Command:** `/replaceblock <world_name> <old_block_ids> <new_block_ids>`
- **Example:**
  ```text
  /replaceblock lobby minecraft:gray_wool,minecraft:white_wool minecraft:gray_concrete,minecraft:white_concrete
  ```
- Multiple IDs are comma-separated. Each old block is replaced by a randomly selected new block.
- Matching block properties are preserved; door halves use the same randomly selected door type.
- **Permission:** `replaceblock.command` (default: `op`)

## JVM Startup Recommendations

For large Bedrock worlds on memory-constrained systems, set an explicit heap size (`-Xms` and `-Xmx`) with G1GC and enable `--add-opens` if needed for reflective access.

### Linux / macOS (`start.sh`)

```bash
#!/usr/bin/env bash
java -Xms2G -Xmx5G -XX:+UseG1GC \
  --add-opens java.base/java.lang=ALL-UNNAMED \
  --add-opens java.base/java.io=ALL-UNNAMED \
  -jar powernukkitx.jar
```

### Windows (`start.bat`)

```bat
@echo off
java -Xms2G -Xmx5G -XX:+UseG1GC ^
  --add-opens java.base/java.lang=ALL-UNNAMED ^
  --add-opens java.base/java.io=ALL-UNNAMED ^
  -jar powernukkitx.jar
pause
```

> **Tip:** Always back up your world directory before running large-scale block replacements, and run `save-all` followed by `stop` after completion so LevelDB flushes all changes cleanly to disk.
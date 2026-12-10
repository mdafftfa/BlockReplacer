package org.mdafftfa;

import org.iq80.leveldb.DB;
import org.iq80.leveldb.DBIterator;
import org.powernukkitx.block.Block;
import org.powernukkitx.block.BlockState;
import org.powernukkitx.command.Command;
import org.powernukkitx.command.CommandSender;
import org.powernukkitx.level.Level;
import org.powernukkitx.level.format.IChunk;
import org.powernukkitx.level.format.leveldb.LevelDBProvider;
import org.powernukkitx.plugin.PluginBase;
import org.powernukkitx.scheduler.TaskHandler;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

public class BlockReplacer extends PluginBase {

    private TaskHandler activeTask = null;

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("replaceblock")) {
            return false;
        }

        if (activeTask != null && !activeTask.isCancelled()) {
            sender.sendMessage("§cA block replacement task is already running! Please wait until it finishes.");
            return true;
        }

        if (args.length < 3) {
            sender.sendMessage("§eUsage: /replaceblock <world_name> <old_block_id> <new_block_id>");
            sender.sendMessage("§7Example: /replaceblock carrdale minecraft:gray_wool minecraft:gray_concrete");
            return true;
        }

        String worldName = args[0];
        String oldBlockId = args[1];
        String newBlockId = args[2];

        Level level = getServer().getLevelByName(worldName);
        if (level == null) {
            sender.sendMessage("§cWorld '" + worldName + "' not found or not loaded.");
            return true;
        }

        Block oldBlock = Block.get(oldBlockId);
        Block newBlock = Block.get(newBlockId);

        if (oldBlock == null || newBlock == null) {
            sender.sendMessage("§cInvalid block ID! Use a valid identifier such as minecraft:gray_wool.");
            return true;
        }

        BlockState oldState = oldBlock.getBlockState();
        BlockState newState = newBlock.getBlockState();

        sender.sendMessage("§aScanning registered chunks in world '" + worldName + "'...");

        Queue<long[]> chunkQueue = collectRegisteredChunks(level);
        if (chunkQueue.isEmpty()) {
            sender.sendMessage("§eNo registered chunks found.");
            return true;
        }

        int totalChunks = chunkQueue.size();
        sender.sendMessage("§aFound §e" + totalChunks + " §achunks. Starting gradual replacement...");

        final int chunksPerTick = 5;
        final int saveIntervalChunks = 100;
        final int[] processedCount = {0};
        final int[] sinceLastSave = {0};
        final long[] replacedBlocks = {0};

        activeTask = getServer().getScheduler().scheduleRepeatingTask(this, () -> {
            for (int i = 0; i < chunksPerTick; i++) {
                long[] coords = chunkQueue.poll();
                if (coords == null) {
                    level.save(true);
                    sender.sendMessage("§a[Done] Total chunks processed: §e" + processedCount[0]
                            + "§a, total blocks replaced: §e" + replacedBlocks[0]);
                    activeTask.cancel();
                    activeTask = null;
                    return;
                }

                int chunkX = (int) coords[0];
                int chunkZ = (int) coords[1];

                IChunk chunk = level.getChunk(chunkX, chunkZ, true);
                if (chunk == null) {
                    continue;
                }

                int minY = level.getMinHeight();
                int maxY = level.getMaxHeight();
                boolean modified = false;

                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        for (int y = minY; y < maxY; y++) {
                            if (chunk.getBlockState(x, y, z).getIdentifier().equals(oldState.getIdentifier())) {
                                chunk.setBlockState(x, y, z, newState);
                                replacedBlocks[0]++;
                                modified = true;
                            }
                        }
                    }
                }

                if (modified) {
                    chunk.setChanged();
                }

                processedCount[0]++;
                sinceLastSave[0]++;

                if (sinceLastSave[0] >= saveIntervalChunks) {
                    sinceLastSave[0] = 0;
                    level.save(true);
                }

                if (!modified && !level.isChunkInUse(chunkX, chunkZ)) {
                    unloadChunkSafely(level, chunkX, chunkZ);
                }
            }

            if (processedCount[0] % 500 == 0) {
                sender.sendMessage("§7Progress: " + processedCount[0] + "/" + totalChunks
                        + " chunks (" + replacedBlocks[0] + " blocks replaced)...");
            }
        }, 1);

        return true;
    }

    private void unloadChunkSafely(Level level, int chunkX, int chunkZ) {
        try {
            level.unloadChunk(chunkX, chunkZ, true, false);
        } catch (NoSuchMethodError | Exception ignored) {
            try {
                var method = level.getClass().getMethod("unloadChunk", int.class, int.class, boolean.class);
                method.invoke(level, chunkX, chunkZ, true);
            } catch (Exception ignoredToo) {
            }
        }
    }

    private Queue<long[]> collectRegisteredChunks(Level level) {
        Set<Long> uniqueKeys = new HashSet<>();
        Queue<long[]> result = new ArrayDeque<>();

        // Include chunks currently loaded in memory
        level.getChunks().values().forEach(chunk -> {
            long hash = Level.chunkHash(chunk.getX(), chunk.getZ());
            if (uniqueKeys.add(hash)) {
                result.add(new long[]{chunk.getX(), chunk.getZ()});
            }
        });

        // Scan chunks stored in the LevelDB world provider
        if (level.getProvider() instanceof LevelDBProvider dbProvider) {
            try {
                Object dbHandle = findDatabaseHandle(dbProvider);
                if (dbHandle == null) {
                    getLogger().error("Database handle not found in LevelDBProvider!");
                    logProviderStructure(dbProvider);
                    return result;
                }

                iterateKeysFromHandle(dbHandle, uniqueKeys, result);
            } catch (Exception e) {
                getLogger().error("Failed to read registered chunks from LevelDBProvider", e);
            }
        }

        return result;
    }

    private void iterateKeysFromHandle(Object dbHandle, Set<Long> uniqueKeys, Queue<long[]> result) throws Exception {
        if (dbHandle instanceof DB db) {
            try (DBIterator iterator = db.iterator()) {
                for (iterator.seekToFirst(); iterator.hasNext(); iterator.next()) {
                    extractChunkFromKey(iterator.peekNext().getKey(), uniqueKeys, result);
                }
            }
            return;
        }

        var iteratorMethod = dbHandle.getClass().getMethod("iterator");
        iteratorMethod.setAccessible(true);
        Object iteratorObj = iteratorMethod.invoke(dbHandle);
        if (iteratorObj == null) return;

        var hasNextMethod = iteratorObj.getClass().getMethod("hasNext");
        var nextMethod = iteratorObj.getClass().getMethod("next");
        var peekNextMethod = iteratorObj.getClass().getMethod("peekNext");
        hasNextMethod.setAccessible(true);
        nextMethod.setAccessible(true);
        peekNextMethod.setAccessible(true);

        try {
            var seekToFirst = iteratorObj.getClass().getMethod("seekToFirst");
            seekToFirst.setAccessible(true);
            seekToFirst.invoke(iteratorObj);
        } catch (NoSuchMethodException ignored) {
        }

        while ((boolean) hasNextMethod.invoke(iteratorObj)) {
            Object entry = peekNextMethod.invoke(iteratorObj);
            if (entry != null) {
                var getKeyMethod = entry.getClass().getMethod("getKey");
                getKeyMethod.setAccessible(true);
                byte[] key = (byte[]) getKeyMethod.invoke(entry);
                extractChunkFromKey(key, uniqueKeys, result);
            }
            nextMethod.invoke(iteratorObj);
        }

        if (iteratorObj instanceof AutoCloseable closeable) {
            closeable.close();
        }
    }

    private void extractChunkFromKey(byte[] key, Set<Long> uniqueKeys, Queue<long[]> result) {
        if (key == null) return;
        // Bedrock LevelDB chunk keys start with 8 bytes (little-endian chunkX, chunkZ)
        // followed by a tag byte (e.g., 0x2F = SubChunkPrefix, 0x2C = Version, 0x76 = LegacyVersion)
        if (key.length == 9 || key.length == 10) {
            byte tag = key[8];
            if (tag == 0x2F || tag == 0x2C || tag == 0x76) {
                ByteBuffer buf = ByteBuffer.wrap(key, 0, 8).order(ByteOrder.LITTLE_ENDIAN);
                int chunkX = buf.getInt();
                int chunkZ = buf.getInt();
                long hash = Level.chunkHash(chunkX, chunkZ);
                if (uniqueKeys.add(hash)) {
                    result.add(new long[]{chunkX, chunkZ});
                }
            }
        }
    }

    private Object findDatabaseHandle(Object provider) {
        if (provider == null) return null;

        Class<?> clazz = provider.getClass();
        while (clazz != null && clazz != Object.class) {
            for (var method : clazz.getDeclaredMethods()) {
                if (method.getParameterCount() == 0) {
                    String name = method.getName().toLowerCase();
                    if (name.contains("db") || name.contains("database")) {
                        try {
                            method.setAccessible(true);
                            Object val = method.invoke(provider);
                            if (val != null && isLevelDBLike(val)) {
                                return val;
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
            }

            for (var field : clazz.getDeclaredFields()) {
                try {
                    field.setAccessible(true);
                    Object val = field.get(provider);
                    if (val == null) continue;
                    if (isLevelDBLike(val)) {
                        return val;
                    }
                    if (!val.getClass().getName().startsWith("java.")) {
                        for (var nested : val.getClass().getDeclaredFields()) {
                            nested.setAccessible(true);
                            Object nestedVal = nested.get(val);
                            if (nestedVal != null && isLevelDBLike(nestedVal)) {
                                return nestedVal;
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

    private boolean isLevelDBLike(Object obj) {
        if (obj == null) return false;
        if (obj instanceof DB) return true;
        if (obj instanceof Iterable<?> || obj instanceof Map<?, ?>) {
            return false;
        }
        String className = obj.getClass().getName().toLowerCase();
        if (!className.contains("db") && !className.contains("level")) {
            return false;
        }
        try {
            obj.getClass().getMethod("iterator");
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private void logProviderStructure(Object provider) {
        getLogger().warning("Provider class: " + provider.getClass().getName());
        Class<?> clazz = provider.getClass();
        while (clazz != null && clazz != Object.class) {
            for (var f : clazz.getDeclaredFields()) {
                getLogger().warning("  [" + clazz.getSimpleName() + "] field: " + f.getName() + " -> " + f.getType().getName());
            }
            for (var m : clazz.getDeclaredMethods()) {
                if (m.getParameterCount() == 0) {
                    getLogger().warning("  [" + clazz.getSimpleName() + "] method: " + m.getName() + "() -> " + m.getReturnType().getName());
                }
            }
            clazz = clazz.getSuperclass();
        }
    }
}
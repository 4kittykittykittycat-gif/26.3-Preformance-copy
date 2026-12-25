package incari.client.mission;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/**
 * What an army has built and broken to get at somebody, and the map put back after: when they're gone, or
 * the next time the place is entered if the page was closed on them. Server thread.
 */
final class Works {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "unstable-works";
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private final Region region;
    private final Set<BlockPos> changed = new LinkedHashSet<>();

    Works(Region region) {
        this.region = region;
    }

    private static Path file(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve(FILE);
    }

    private void change(ServerLevel level, BlockPos pos, BlockState to) {
        if (this.changed.add(pos.immutable())) {
            try {
                Files.writeString(file(level), pos.getX() + " " + pos.getY() + " " + pos.getZ() + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                LOGGER.warn("[Unstable] Couldn't note a changed block", e);
            }
        }
        level.setBlock(pos, to, FLAGS);
    }

    void place(ServerLevel level, BlockPos pos) {
        this.change(level, pos, Blocks.COBBLESTONE.defaultBlockState());
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.STONE_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 0.9F);
    }

    /** Breaks one, if it can be broken: nothing with something inside it, and nothing unbreakable. */
    boolean smash(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.hasBlockEntity() || state.getDestroySpeed(level, pos) < 0 || this.changed.size() > 400) {
            return false;
        }
        level.levelEvent(2001, pos, Block.getId(state));
        this.change(level, pos, Blocks.AIR.defaultBlockState());
        return true;
    }

    /** Everything as it was. */
    void undo(ServerLevel level) {
        Path file = file(level);
        try {
            if (this.changed.isEmpty() && Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String[] p = line.split(" ");
                    if (p.length == 3) {
                        this.changed.add(new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])));
                    }
                }
            }
            Files.deleteIfExists(file);
        } catch (IOException | NumberFormatException e) {
            LOGGER.warn("[Unstable] Couldn't read which blocks were changed", e);
        }
        if (this.changed.isEmpty()) {
            return;
        }
        List<BlockPos> all = new ArrayList<>(this.changed);
        for (BlockPos pos : all) {
            level.setBlock(pos, this.region.block(pos.getX(), pos.getY(), pos.getZ()), FLAGS);
        }
        LOGGER.info("[Unstable] {} blocks put back as they were", all.size());
        this.changed.clear();
    }
}

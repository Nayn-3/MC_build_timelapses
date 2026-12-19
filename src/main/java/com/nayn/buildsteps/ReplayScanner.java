package com.nayn.buildsteps;

import com.moulberry.flashback.Flashback;
import com.moulberry.flashback.playback.ReplayServer;
import com.moulberry.flashback.record.FlashbackChunkMeta;
import com.moulberry.flashback.record.FlashbackMeta;
import com.nayn.buildsteps.mixin.ReplayServerAccessor;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the raw Flashback replay files (without playing them) and lists every block change with its tick.
 * Local block breaking is recorded by Flashback as ClientboundBlockUpdatePacket, other changes may arrive
 * as ClientboundSectionBlocksUpdatePacket.
 */
public final class ReplayScanner {

    public record BlockChange(int tick, BlockPos pos, BlockState state) {}

    private static final String ACTION_NEXT_TICK = "action/next_tick";
    private static final String ACTION_GAME_PACKET = "action/game_packet";

    private ReplayScanner() {}

    public static List<BlockChange> scan(ReplayServer server) throws IOException {
        FileSystem fileSystem = ((ReplayServerAccessor) server).buildsteps$getPlaybackFileSystem();
        if (fileSystem == null) {
            throw new IOException("Replay file system is not open");
        }

        StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> codec =
            GameProtocols.CLIENTBOUND_TEMPLATE.bind(RegistryFriendlyByteBuf.decorator(server.registryAccess())).codec();

        FlashbackMeta meta = server.getMetadata();
        List<BlockChange> changes = new ArrayList<>();

        int chunkStartTick = 0;
        for (Map.Entry<String, FlashbackChunkMeta> entry : meta.chunks.entrySet()) {
            Path path = fileSystem.getPath("/" + entry.getKey());
            byte[] bytes = Files.readAllBytes(path);
            scanChunk(bytes, chunkStartTick, codec, server, changes);
            chunkStartTick += entry.getValue().duration;
        }

        return changes;
    }

    private static void scanChunk(byte[] bytes, int startTick, StreamCodec<ByteBuf, Packet<? super ClientGamePacketListener>> codec,
                                  ReplayServer server, List<BlockChange> out) throws IOException {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));

        if (buf.readInt() != Flashback.MAGIC) {
            throw new IOException("Invalid replay chunk (bad magic)");
        }

        // Action id table
        Map<Integer, String> actionNames = new HashMap<>();
        int actionCount = buf.readVarInt();
        for (int i = 0; i < actionCount; i++) {
            Identifier name = buf.readIdentifier();
            actionNames.put(i, name.getPath());
        }

        // Skip the snapshot: it describes the world at the start of the chunk, not changes
        int snapshotSize = buf.readInt();
        buf.skipBytes(snapshotSize);

        int tick = startTick;
        while (buf.isReadable()) {
            int id = buf.readVarInt();
            int size = buf.readInt();
            String name = actionNames.get(id);

            if (ACTION_NEXT_TICK.equals(name)) {
                buf.skipBytes(size);
                tick += 1;
                continue;
            }

            if (!ACTION_GAME_PACKET.equals(name)) {
                buf.skipBytes(size);
                continue;
            }

            ByteBuf slice = buf.readSlice(size);
            Packet<? super ClientGamePacketListener> packet;
            try {
                packet = codec.decode(new RegistryFriendlyByteBuf(slice, server.registryAccess()));
            } catch (Exception e) {
                continue; // undecodable packet, irrelevant for us
            }

            final int currentTick = tick;
            if (packet instanceof ClientboundBlockUpdatePacket blockUpdate) {
                out.add(new BlockChange(currentTick, blockUpdate.getPos().immutable(), blockUpdate.getBlockState()));
            } else if (packet instanceof ClientboundSectionBlocksUpdatePacket sectionUpdate) {
                sectionUpdate.runUpdates((pos, state) -> out.add(new BlockChange(currentTick, pos.immutable(), state)));
            }
        }
    }

}

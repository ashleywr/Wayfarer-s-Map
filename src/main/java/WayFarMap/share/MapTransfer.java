package WayFarMap.share;

import java.util.UUID;

import WayFarMap.WayFarMap;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/** Protocol 6. The second half of Hello identifies the local folder after learning the server's world ID. */
public final class MapTransfer implements IMessage {

    public static final int READY = 1, CHECKPOINT = 2, STORED = 3, UPLOAD_RESULT = 4;
    public int kind, dimension, count;
    public long serial, stamp;
    public UUID mapId;

    public MapTransfer() {}

    public MapTransfer(int kind, int dimension, long serial, long stamp, int count) {
        this.kind = kind;
        this.dimension = dimension;
        this.serial = serial;
        this.stamp = stamp;
        this.count = count;
    }

    public static MapTransfer ready(UUID mapId) {
        MapTransfer ready = new MapTransfer(READY, 0, 0, System.currentTimeMillis(), 0);
        ready.mapId = mapId;
        return ready;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        if (buf.readableBytes() < 25) return;
        int type = buf.readUnsignedByte();
        dimension = buf.readInt();
        serial = buf.readLong();
        stamp = buf.readLong();
        count = buf.readInt();
        if (type == READY && buf.readableBytes() == 16) mapId = new UUID(buf.readLong(), buf.readLong());
        if (buf.readableBytes() == 0 && count >= 0 && (type != READY || mapId != null)) kind = type;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(kind);
        buf.writeInt(dimension);
        buf.writeLong(serial);
        buf.writeLong(stamp);
        buf.writeInt(count);
        if (kind == READY) {
            buf.writeLong(mapId.getMostSignificantBits());
            buf.writeLong(mapId.getLeastSignificantBits());
        }
    }

    public static final class Server implements IMessageHandler<MapTransfer, IMessage> {

        @Override
        public IMessage onMessage(MapTransfer message, MessageContext context) {
            if (message.kind != READY && message.kind != STORED) return null;
            RequestLimits.Kind limit = message.kind == READY ? RequestLimits.Kind.MAP_READY : RequestLimits.Kind.STORED;
            if (RequestLimits.allow(context.getServerHandler(), limit)) {
                TeamMapServer.receive(context.getServerHandler().playerEntity, message);
            }
            return null;
        }
    }

    public static final class Client implements IMessageHandler<MapTransfer, IMessage> {

        @Override
        public IMessage onMessage(MapTransfer message, MessageContext context) {
            if (message.kind == READY || message.kind == CHECKPOINT || message.kind == UPLOAD_RESULT)
                WayFarMap.proxy.receiveTeamMap(message);
            return null;
        }
    }
}

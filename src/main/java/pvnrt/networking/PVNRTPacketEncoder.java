package pvnrt.networking;

import net.minecraft.network.INetHandler;
import net.minecraft.util.ResourceLocation;

public abstract class PVNRTPacketEncoder<Packet extends PVNRTPacket> {

    protected PVNRTPacketEncoder() {}

    /**
     * Unique ID of this packet.
     */
    public abstract ResourceLocation getPacketID();

    /**
     * Encode the data into given byte buffer.
     */
    public void writePacket(PVNRTPacketBuffer buffer, Packet packet) {
        throw new UnsupportedOperationException("Wrong side");
    }

    /**
     * Decode byte buffer into packet object.
     */
    public Packet readPacket(PVNRTPacketBuffer buffer) {
        throw new UnsupportedOperationException("Wrong side");
    }

    /**
     * Process the received packet.
     *
     */
    public void process(Packet packet) {
        throw new UnsupportedOperationException("Wrong side");
    }

    /**
     * This will be called just before {@link #process(PVNRTPacket)}} to inform the handler about the source and
     * type of
     * connection.
     */
    public void setINetHandler(INetHandler handler, Packet packet) {}
}

package com.gtnewhorizons.pvnrt.network;

public enum PVnRTPacketType {

    GasFlows(new GasFlowsCodec()),
    GasReading(new GasReadingCodec()),
    //
    ;

    public static final PVnRTPacketType[] VALUES = values();

    public final PacketCodec<PVnRTPacket> codec;

    @SuppressWarnings({ "rawtypes", "unchecked" })
    PVnRTPacketType(PacketCodec codec) {
        this.codec = codec;
    }
}

package com.gtnewhorizons.pvnrt.network;

public interface PVnRTPacket {
    PVnRTPacketType packetType();

    default void dispose() {

    }
}

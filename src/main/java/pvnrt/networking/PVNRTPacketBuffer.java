package pvnrt.networking;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import cpw.mods.fml.common.network.ByteBufUtils;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

@SuppressWarnings({ "unused", "UnusedReturnValue" })
public class PVNRTPacketBuffer extends PacketBuffer {

    public PVNRTPacketBuffer(ByteBuf wrapped) {
        super(wrapped);
    }

    public void writeCompoundTag(NBTTagCompound nbt) {
        try {
            super.writeNBTTagCompoundToBuffer(nbt);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public NBTTagCompound readCompoundTag() {
        try {
            return super.readNBTTagCompoundFromBuffer();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public void writeItemStack(ItemStack stack) {
        try {
            super.writeItemStackToBuffer(stack);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public @NotNull ItemStack readItemStack() {
        try {
            return super.readItemStackFromBuffer();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public void writeFluidStack(FluidStack stack) {
        writeString(FluidRegistry.getFluidName(stack.getFluid()));
        writeVarInt(stack.amount);
        writeCompoundTag(stack.tag);
    }

    public @NotNull FluidStack readFluidStack() {
        return new FluidStack(FluidRegistry.getFluid(readString(8192)), readVarInt(), readCompoundTag());
    }

    public void writeVarInt(int i) {
        ByteBufUtils.writeVarInt(this, i, 5);
    }

    public int readVarInt() {
        return readVarIntFromBuffer();
    }

    private void writeString(String s) {
        try {
            writeStringToBuffer(s);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public String readString(int maxLength) {
        try {
            return readStringFromBuffer(maxLength);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public ResourceLocation readResourceLocation() {
        return new ResourceLocation(readString(4096));
    }

    public void writeResourceLocation(ResourceLocation loc) {
        writeString(loc.toString());
    }

    public interface Encoder<T> {

        void encode(T value, PVNRTPacketBuffer buffer);
    }

    public interface Decoder<T> {

        T decode(PVNRTPacketBuffer buffer);
    }

    public <T> void writeArray(T[] array, Encoder<T> encoder) {
        writeVarInt(array.length);

        for (T value : array) {
            encoder.encode(value, this);
        }
    }

    public <T> T[] readArray(T[] zeroLength, Decoder<T> decoder) {
        T[] out = Arrays.copyOf(zeroLength, readVarInt());

        for (int i = 0; i < out.length; i++) {
            out[i] = decoder.decode(this);
        }

        return out;
    }

    public PVNRTPacketBuffer writeByteArray(byte[] array, int offset, int length) {
        writeVarInt(length);

        writeBytes(array, offset, length);

        return this;
    }

    public byte[] readByteArray(byte[] cached) {
        int len = readVarInt();
        byte[] out = cached != null && len < cached.length ? cached : new byte[len];

        readBytes(out, 0, len);

        return out;
    }

    public PVNRTPacketBuffer writeByteBuf(ByteBuf buffer) {
        byte[] data = new byte[buffer.readableBytes()];
        buffer.readBytes(data);

        writeBytes(data);
        return this;
    }

    public ByteBuf readByteBuf() {
        return Unpooled.wrappedBuffer(readByteArray(null));
    }

    public PVNRTPacketBuffer writeByteBuffer(ByteBuffer buffer) {
        byte[] data = new byte[buffer.remaining()];
        buffer.get(data);

        writeBytes(data);
        return this;
    }

    public ByteBuffer readByteBuffer() {
        return ByteBuffer.wrap(readByteArray(null));
    }

    public <T> void writeList(List<T> list, Encoder<T> encoder) {
        writeVarInt(list.size());

        for (T value : list) {
            encoder.encode(value, this);
        }
    }

    public <T> ArrayList<T> readList(Decoder<T> decoder) {
        int len = readVarInt();

        ArrayList<T> out = new ArrayList<>(len);

        for (int i = 0; i < len; i++) {
            out.add(decoder.decode(this));
        }

        return out;
    }

    public PVNRTPacketBuffer writeBlockID(int id) {
        writeVarInt(id);

        return this;
    }

    public int readBlockID() {
        return readVarInt();
    }

    private int lastCachedBlock = -1;
    private Block cache;

    public PVNRTPacketBuffer writeBlock(Block block) {
        if (block == cache) {
            writeBlockID(lastCachedBlock);
        } else {
            cache = block;
            lastCachedBlock = Block.getIdFromBlock(block);

            writeBlockID(lastCachedBlock);
        }

        return this;
    }

    public Block readBlock() {
        int id = readBlockID();

        if (id == lastCachedBlock) return cache;

        lastCachedBlock = id;
        cache = Block.getBlockById(id);

        return cache;
    }

    public PVNRTPacketBuffer writeBlockMeta(int meta) {
        writeVarInt(meta);

        return this;
    }

    public int readBlockMeta() {
        return readVarInt();
    }

}

package cn.itcraft.jxlsb.format;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * 可增长的小端字节缓冲写入器。
 *
 * <p>替代 {@code ByteArrayOutputStream} 的逐字节虚调用与增长拷贝，
 * 为 BIFF12 写入提供直接的数组访问。非线程安全，仅供单个 Writer 使用。
 */
final class ByteBufferWriter {

    private byte[] buffer;
    private int count;

    ByteBufferWriter(int initialCapacity) {
        this.buffer = new byte[Math.max(16, initialCapacity)];
    }

    void write(int value) {
        ensure(1);
        buffer[count++] = (byte) value;
    }

    void write(byte[] data) {
        write(data, 0, data.length);
    }

    void write(byte[] data, int offset, int length) {
        ensure(length);
        System.arraycopy(data, offset, buffer, count, length);
        count += length;
    }

    void writeShortLE(int value) {
        ensure(2);
        buffer[count] = (byte) value;
        buffer[count + 1] = (byte) (value >>> 8);
        count += 2;
    }

    void writeIntLE(int value) {
        ensure(4);
        buffer[count] = (byte) value;
        buffer[count + 1] = (byte) (value >>> 8);
        buffer[count + 2] = (byte) (value >>> 16);
        buffer[count + 3] = (byte) (value >>> 24);
        count += 4;
    }

    void writeLongLE(long value) {
        writeIntLE((int) value);
        writeIntLE((int) (value >>> 32));
    }

    void writeCell(int column, int styleIndex) {
        ensure(8);
        buffer[count] = (byte) column;
        buffer[count + 1] = (byte) (column >>> 8);
        buffer[count + 2] = (byte) (column >>> 16);
        buffer[count + 3] = (byte) (column >>> 24);
        buffer[count + 4] = (byte) styleIndex;
        buffer[count + 5] = (byte) (styleIndex >>> 8);
        buffer[count + 6] = (byte) (styleIndex >>> 16);
        buffer[count + 7] = 0;
        count += 8;
    }

    void setIntLEAt(int offset, int value) {
        if (offset < 0 || offset + 4 > count) {
            throw new IndexOutOfBoundsException("offset=" + offset + ", count=" + count);
        }
        buffer[offset] = (byte) value;
        buffer[offset + 1] = (byte) (value >>> 8);
        buffer[offset + 2] = (byte) (value >>> 16);
        buffer[offset + 3] = (byte) (value >>> 24);
    }

    int size() {
        return count;
    }

    void reset() {
        count = 0;
    }

    byte[] toByteArray() {
        return Arrays.copyOf(buffer, count);
    }

    void writeTo(OutputStream out) throws IOException {
        out.write(buffer, 0, count);
    }

    private void ensure(int extra) {
        int required = count + extra;
        if (required <= buffer.length) {
            return;
        }
        int capacity = buffer.length;
        while (capacity < required) {
            capacity = capacity < 1_048_576 ? capacity << 1 : capacity + (capacity >> 1);
        }
        buffer = Arrays.copyOf(buffer, capacity);
    }
}

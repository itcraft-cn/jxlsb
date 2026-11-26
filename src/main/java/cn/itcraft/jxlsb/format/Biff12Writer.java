package cn.itcraft.jxlsb.format;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * BIFF12记录写入器
 * 严格按照MS-XLSB规范2.1.4节实现
 */
public final class Biff12Writer {
    
    // 变长编码阈值常量（MS-XLSB规范2.1.4节）
    /** 单字节变长整数最大值 (0x7F) */
    private static final int VAR_INT_1BYTE_MAX = 0x7F;
    /** 单字节变长大小最大值 */
    private static final int VAR_SIZE_1BYTE_MAX = 127;
    /** 双字节变长大小最大值 */
    private static final int VAR_SIZE_2BYTE_MAX = 16383;
    /** 三字节变长大小最大值 */
    private static final int VAR_SIZE_3BYTE_MAX = 2097151;
    /** 高位续位标志 (0x80) */
    private static final int VAR_CONTINUE_FLAG = 0x80;
    
    private final ByteBufferWriter buffer;
    
    public Biff12Writer() {
        this(64 * 1024);
    }
    
    public Biff12Writer(int estimatedSize) {
        this.buffer = new ByteBufferWriter(estimatedSize);
    }

    /**
     * 在指定偏移回填一个小端 int（用于事后修补维度等字段）。
     */
    public void setIntLEAt(int offset, int value) {
        buffer.setIntLEAt(offset, value);
    }
    
    /**
     * 写入记录头（记录类型 + 记录大小）
     * 使用变长编码
     */
    public void writeRecordHeader(int recordType, int recordSize) throws IOException {
        writeVarInt(recordType);
        writeVarSize(recordSize);
    }
    
    /**
     * 写入变长整数（用于记录类型）
     * 规则：高位置1表示需要下一字节，实际值用低7位
     */
    private void writeVarInt(int value) throws IOException {
        if (value > VAR_INT_1BYTE_MAX) {
            buffer.write((value & 0x7F) | VAR_CONTINUE_FLAG);
            buffer.write((value >> 7) & 0x7F);     // 高7位
        } else {
            buffer.write(value & 0x7F);
        }
    }
    
    /**
     * 写入变长大小（用于记录大小）
     * 规则：高位置1表示需要下一字节，最多4字节
     */
    private void writeVarSize(int value) throws IOException {
        if (value <= VAR_SIZE_1BYTE_MAX) {
            buffer.write(value);
        } else if (value <= VAR_SIZE_2BYTE_MAX) {
            buffer.write((value & 0x7F) | VAR_CONTINUE_FLAG);
            buffer.write((value >> 7) & 0x7F);
        } else if (value <= VAR_SIZE_3BYTE_MAX) {
            buffer.write((value & 0x7F) | VAR_CONTINUE_FLAG);
            buffer.write(((value >> 7) & 0x7F) | VAR_CONTINUE_FLAG);
            buffer.write((value >> 14) & 0x7F);
        } else {
            buffer.write((value & 0x7F) | VAR_CONTINUE_FLAG);
            buffer.write(((value >> 7) & 0x7F) | VAR_CONTINUE_FLAG);
            buffer.write(((value >> 14) & 0x7F) | VAR_CONTINUE_FLAG);
            buffer.write((value >> 21) & 0x7F);
        }
    }
    
    /**
     * 写入小端序int（使用实例buffer优化）
     */
    public void writeIntLE(int value) throws IOException {
        buffer.writeIntLE(value);
    }
    
    /**
     * 写入小端序short
     */
    public void writeShortLE(int value) throws IOException {
        buffer.writeShortLE(value);
    }
    
    /**
     * 写入小端序long
     */
    public void writeLongLE(long value) throws IOException {
        buffer.writeLongLE(value);
    }
    
    /**
     * 写入小端序double
     */
    public void writeDoubleLE(double value) throws IOException {
        writeLongLE(Double.doubleToLongBits(value));
    }
    
    /**
     * 写入字节数组
     */
    public void writeBytes(byte[] data) throws IOException {
        buffer.write(data);
    }
    
    /**
     * 写入XLWideString（UTF-16LE字符串）
     * 格式：长度(4字节) + 字符数据(UTF-16LE)
     */
    public void writeXLWideString(String str) throws IOException {
        if (str == null || str.isEmpty()) {
            writeIntLE(0);
            return;
        }
        byte[] utf16le = str.getBytes(StandardCharsets.UTF_16LE);
        writeIntLE(str.length());  // 字符数，不是字节数
        buffer.write(utf16le);
    }
    
    /**
     * 写入Cell结构（8字节）
     * 格式：column(4) + iStyleRef(3字节,小端序低24位) + flags(1字节)
     */
    public void writeCell(int column, int styleIndex) throws IOException {
        buffer.writeCell(column, styleIndex);
    }
    
    /**
     * 写入空记录（只有头，没有数据）
     */
    public void writeEmptyRecord(int recordType) throws IOException {
        writeRecordHeader(recordType, 0);
    }
    
    public byte[] toByteArray() {
        return buffer.toByteArray();
    }

    /** 直接写入输出流，避免 toByteArray 的整块复制。 */
    public void writeTo(OutputStream out) throws IOException {
        buffer.writeTo(out);
    }
    
    public int size() {
        return buffer.size();
    }
    
    public void reset() {
        buffer.reset();
    }
}
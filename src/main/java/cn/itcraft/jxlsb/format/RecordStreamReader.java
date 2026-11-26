package cn.itcraft.jxlsb.format;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/**
 * BIFF12 记录流读取器。
 *
 * <p>统一处理“变长记录头 + 按记录长度读满”的扫描逻辑，替代各解析器各自的固定缓冲实现：
 * <ul>
 *   <li>缓冲按需扩容，记录跨越原缓冲边界时不会重扫或丢数据；</li>
 *   <li>记录大小受 {@link Limits#MAX_RECORD_SIZE} 硬上限约束，恶意长度不会触发巨量分配；</li>
 *   <li>读取无进展（连续返回 0 或 EOF 处仍有半条记录）时明确返回/抛错，不会死循环；</li>
 *   <li>消费完大记录后缓冲回落到初始容量，避免长期占用。</li>
 * </ul>
 *
 * <p>本类不是线程安全的，且不负责接口语义之外的容错；调用方按需决定是否关闭底层流。
 *
 * @author AI架构师
 * @since 1.3.0
 */
final class RecordStreamReader implements AutoCloseable {

    /** 记录处理回调。buffer 中 [offset, offset + length) 为完整记录负载。 */
    interface RecordHandler {
        void onRecord(int recordType, byte[] buffer, int offset, int length) throws IOException;
    }

    private static final int INITIAL_BUFFER_SIZE = 8192;
    private static final int SHRINK_TIMES = 4;
    private static final int SHRINK_THRESHOLD = INITIAL_BUFFER_SIZE * SHRINK_TIMES;
    private static final int MAX_CONSECUTIVE_ZERO_READS = 16;

    private final InputStream inputStream;
    private final int maxRecordSize;

    private byte[] buffer = new byte[INITIAL_BUFFER_SIZE];
    private int pos = 0;
    private int length = 0;
    private boolean eof = false;

    RecordStreamReader(InputStream inputStream) {
        this(inputStream, Limits.MAX_RECORD_SIZE);
    }

    RecordStreamReader(InputStream inputStream, int maxRecordSize) {
        if (maxRecordSize <= 0) {
            throw new IllegalArgumentException("maxRecordSize must be positive");
        }
        this.inputStream = inputStream;
        this.maxRecordSize = maxRecordSize;
    }

    /**
     * 读取并分发全部记录，直到流结束或尾部记录不完整。
     */
    void readAll(RecordHandler handler) throws IOException {
        while (next(handler)) {
            // 继续读取
        }
    }

    /**
     * 读取并分发一条记录。
     *
     * @return true 表示分发了一条记录；false 表示已到流末尾（或仅剩不完整尾部）
     */
    boolean next(RecordHandler handler) throws IOException {
        if (!ensure(2)) {
            return false;
        }

        int type = VarIntReader.readVarInt(buffer, pos);
        int typeSize = VarIntReader.varIntSize(type);
        if (!ensure(typeSize + 1)) {
            return false;
        }

        int sizeBytes = sizeBytesAt(typeSize);
        if (!ensure(typeSize + sizeBytes)) {
            return false;
        }

        int recordSize = VarIntReader.readVarSize(buffer, pos + typeSize);
        if (recordSize < 0) {
            throw new IOException("Invalid negative BIFF12 record size: " + recordSize);
        }
        if (recordSize > maxRecordSize) {
            throw new IOException("BIFF12 record size " + recordSize
                    + " exceeds hard limit " + maxRecordSize);
        }

        long total = (long) typeSize + sizeBytes + recordSize;
        if (total > (long) maxRecordSize + 6) {
            throw new IOException("BIFF12 record total length " + total
                    + " exceeds hard limit " + maxRecordSize);
        }
        if (!ensure((int) total)) {
            return false;
        }

        int payloadOffset = pos + typeSize + sizeBytes;
        handler.onRecord(type, buffer, payloadOffset, recordSize);
        pos += (int) total;

        if (pos == length) {
            pos = 0;
            length = 0;
        }
        return true;
    }

    /**
     * 根据变长大小字段的续位判断其字节数；必要时先确保对应字节已读入。
     *
     * <p>相对当前 {@code pos} 计算偏移，保证 ensure 内部压缩缓冲后索引仍然正确。
     */
    private int sizeBytesAt(int relativeOffset) throws IOException {
        if (!ensure(relativeOffset + 1)) {
            throw new IOException("Unexpected end of BIFF12 record header");
        }
        if ((buffer[pos + relativeOffset] & 0x80) == 0) {
            return 1;
        }
        if (!ensure(relativeOffset + 2)) {
            throw new IOException("Unexpected end of BIFF12 record header");
        }
        if ((buffer[pos + relativeOffset + 1] & 0x80) == 0) {
            return 2;
        }
        if (!ensure(relativeOffset + 3)) {
            throw new IOException("Unexpected end of BIFF12 record header");
        }
        if ((buffer[pos + relativeOffset + 2] & 0x80) == 0) {
            return 3;
        }
        if (!ensure(relativeOffset + 4)) {
            throw new IOException("Unexpected end of BIFF12 record header");
        }
        return 4;
    }

    /**
     * 确保从当前 pos 起至少有 required 字节可用。
     *
     * <p>先压缩已消费前缀，再按需扩容；若长时间无进展则抛出 IOException，
     * 避免上游 InputStream 异常返回 0 时造成空转。
     */
    private boolean ensure(int required) throws IOException {
        if (length - pos >= required) {
            return true;
        }

        if (pos > 0) {
            int remaining = length - pos;
            if (remaining > 0) {
                System.arraycopy(buffer, pos, buffer, 0, remaining);
            }
            pos = 0;
            length = remaining;
        }

        if (buffer.length > SHRINK_THRESHOLD && length < SHRINK_THRESHOLD) {
            int target = Math.max(INITIAL_BUFFER_SIZE, length);
            buffer = Arrays.copyOf(buffer, target);
        }

        if (required > buffer.length) {
            if (required > maxRecordSize + 6) {
                throw new IOException("Requested BIFF12 record buffer " + required
                        + " exceeds hard limit " + maxRecordSize);
            }
            int capacity = buffer.length;
            while (capacity < required) {
                int grown = capacity < 65536 ? capacity * 2 : capacity + (capacity >> 1);
                if (grown <= capacity || grown > maxRecordSize + 6) {
                    capacity = required;
                    break;
                }
                capacity = grown;
            }
            buffer = Arrays.copyOf(buffer, capacity);
        }

        int zeroReads = 0;
        while (length < required && !eof) {
            int read = inputStream.read(buffer, length, buffer.length - length);
            if (read < 0) {
                eof = true;
                break;
            }
            if (read == 0) {
                zeroReads++;
                if (zeroReads > MAX_CONSECUTIVE_ZERO_READS) {
                    throw new IOException("InputStream made no progress while reading BIFF12 record");
                }
                continue;
            }
            zeroReads = 0;
            length += read;
        }

        return length >= required;
    }

    @Override
    public void close() throws IOException {
        inputStream.close();
    }
}

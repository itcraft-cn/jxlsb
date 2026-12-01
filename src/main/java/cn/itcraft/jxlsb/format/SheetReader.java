package cn.itcraft.jxlsb.format;

import cn.itcraft.jxlsb.api.CellData;
import cn.itcraft.jxlsb.api.RowHandler;
import cn.itcraft.jxlsb.exception.XlsbException;
import cn.itcraft.jxlsb.format.record.reader.*;
import cn.itcraft.jxlsb.memory.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * Sheet读取器
 * 
 * <p>流式解析worksheet.bin，通过RowHandler回调处理行数据。
 * 
 * <p>支持的记录类型：
 * <ul>
 *   <li>BrtRowHdr - 行头</li>
 *   <li>BrtCellRk - RK编码数字</li>
 *   <li>BrtCellReal - Double数字</li>
 *   <li>BrtCellSt - SST字符串引用</li>
 *   <li>BrtCellBool - 布尔值</li>
 *   <li>BrtCellBlank - 空白单元格</li>
 *   <li>BrtCellIsst - 内联字符串</li>
 * </ul>
 * 
 * @author AI架构师
 * @since 1.0.0
 */
public final class SheetReader implements AutoCloseable {
    
    public static final class BatchCompleteException extends RuntimeException {
    }
    
    private final InputStream inputStream;
    private final SharedStringsTable sst;
    private final OffHeapAllocator allocator;
    private int currentRow = -1;
    private RowHandler currentHandler = null;

    /** 分页续读使用的持久缓冲，避免每次 readRows 从头解析。 */
    private static final int INITIAL_RANGE_BUFFER = 16384;
    /** rangeBuffer 超过该阈值后，在下一次读取时回落到初始容量。 */
    private static final int MAX_RANGE_BUFFER = 1024 * 1024;

    private byte[] rangeBuffer = new byte[INITIAL_RANGE_BUFFER];
    private int rangePos = 0;
    private int rangeLength = 0;
    private boolean rangeEof = false;
    
    public SheetReader(InputStream inputStream, SharedStringsTable sst) {
        this.inputStream = inputStream;
        this.sst = sst;
        this.allocator = AllocatorFactory.createDefaultAllocator();
    }
    
    private void handleBrtRowHdr(byte[] buffer, int offset, int size, RowHandler handler) {
        if (currentRow >= 0 && currentHandler != null) {
            currentHandler.onRowEnd(currentRow);
        }
        
        if (size < 4) return;
        int row = VarIntReader.readIntLE(buffer, offset);
        if (row < 0 || row >= Limits.MAX_ROWS) {
            return;
        }
        currentRow = row;
        currentHandler = handler;
        
        int numSpans = 0;
        if (size >= 17) {
            numSpans = VarIntReader.readIntLE(buffer, offset + 13);
        }
        
        int lastCol = 0;
        if (numSpans > 0 && size >= 17 + numSpans * 8) {
            int lastSpanOffset = offset + 17 + (numSpans - 1) * 8;
            lastCol = VarIntReader.readIntLE(buffer, lastSpanOffset + 4);
        }
        
        int columnCount = Math.max(1, lastCol + 1);
        handler.onRowStart(currentRow, columnCount);
    }
    
    private void handleBrtCellRk(byte[] buffer, int offset, int size, RowHandler handler) {
        if (size < 12) {
            return;
        }
        int col = VarIntReader.readIntLE(buffer, offset);
        if (!isValidColumn(col)) {
            return;
        }
        int rkValue = VarIntReader.readIntLE(buffer, offset + 8);
        
        double value = VarIntReader.decodeRk(rkValue);
        handler.onCellNumber(currentRow, col, value);
    }
    
    private void handleBrtCellReal(byte[] buffer, int offset, int size, RowHandler handler) {
        if (size < 16) {
            return;
        }
        int col = VarIntReader.readIntLE(buffer, offset);
        if (!isValidColumn(col)) {
            return;
        }
        double value = VarIntReader.readDoubleLE(buffer, offset + 8);
        
        handler.onCellNumber(currentRow, col, value);
    }
    
    private void handleBrtCellSt(byte[] buffer, int offset, int size, RowHandler handler) {
        if (size < 12) {
            return;
        }
        int col = VarIntReader.readIntLE(buffer, offset);
        if (!isValidColumn(col)) {
            return;
        }
        int cch = VarIntReader.readIntLE(buffer, offset + 8);
        if (cch <= 0 || cch > (size - 12) / 2) {
            handler.onCellText(currentRow, col, "");
            return;
        }
        String value = new String(buffer, offset + 12, cch * 2, StandardCharsets.UTF_16LE);
        handler.onCellText(currentRow, col, value);
    }
    
    private void handleBrtCellBool(byte[] buffer, int offset, int size, RowHandler handler) {
        if (size < 9) {
            return;
        }
        int col = VarIntReader.readIntLE(buffer, offset);
        if (!isValidColumn(col)) {
            return;
        }
        boolean value = buffer[offset + 8] != 0;
        
        handler.onCellBoolean(currentRow, col, value);
    }
    
    private void handleBrtCellBlank(byte[] buffer, int offset, int size, RowHandler handler) {
        if (size < 4) {
            return;
        }
        int col = VarIntReader.readIntLE(buffer, offset);
        if (!isValidColumn(col)) {
            return;
        }
        
        handler.onCellBlank(currentRow, col);
    }
    
    private void handleBrtCellIsst(byte[] buffer, int offset, int size, RowHandler handler) {
        if (size < 12) {
            return;
        }
        
        int col = VarIntReader.readIntLE(buffer, offset);
        if (!isValidColumn(col)) {
            return;
        }
        int sstIndex = VarIntReader.readIntLE(buffer, offset + 8);
        if (sstIndex < 0 || sstIndex >= sst.size()) {
            return;
        }
        
        String value = sst.getString(sstIndex);
        handler.onCellText(currentRow, col, value != null ? value : "");
    }
    
    private static boolean isValidColumn(int col) {
        return col >= 0 && col < Limits.MAX_COLUMNS;
    }
    
    /**
     * 从当前游标位置读取 [startRow, endRow) 范围内的行。
     *
     * <p>读取到第一个 row &gt;= endRow 的行头时暂停，该行头不会被消费，
     * 因此下一次调用可以从同一位置继续。返回 endRow 表示已暂停，
     * 返回 -1 表示 sheet 已结束。
     *
     * @param out 结果容器；传 null 时只前进游标、不构造单元格对象
     */
    public int readRange(int startRow, int endRow, List<CellData[]> out) throws IOException {
        CellData[] row = null;
        int maxCol = -1;

        while (true) {
            if (!ensureRange(7)) {
                flushRangeRow(out, row, maxCol);
                return -1;
            }

            int recordStart = rangePos;
            int recordType = VarIntReader.readVarInt(rangeBuffer, recordStart);
            int typeSize = VarIntReader.varIntSize(recordType);
            if (!ensureRange(typeSize + 5)) {
                flushRangeRow(out, row, maxCol);
                return -1;
            }
            int recordSize = VarIntReader.readVarSize(rangeBuffer, recordStart + typeSize);
            int sizeBytes = VarIntReader.varSizeSize(recordSize);
            if (recordSize < 0 || recordSize > Limits.MAX_RECORD_SIZE) {
                throw new IOException("Invalid BIFF12 record size " + recordSize
                        + " (hard limit " + Limits.MAX_RECORD_SIZE + ")");
            }
            int needed = typeSize + sizeBytes + recordSize;
            if (!ensureRange(needed)) {
                flushRangeRow(out, row, maxCol);
                return -1;
            }

            // ensureRange 可能压缩缓冲，重新计算偏移
            recordStart = rangePos;
            recordType = VarIntReader.readVarInt(rangeBuffer, recordStart);
            typeSize = VarIntReader.varIntSize(recordType);
            recordSize = VarIntReader.readVarSize(rangeBuffer, recordStart + typeSize);
            sizeBytes = VarIntReader.varSizeSize(recordSize);
            int payloadPos = recordStart + typeSize + sizeBytes;

            if (recordSize < 0) {
                rangePos = payloadPos + Math.max(0, recordSize);
                continue;
            }

            if (recordType == Biff12RecordType.BrtRowHdr && recordSize >= 4) {
                int rowIndex = VarIntReader.readIntLE(rangeBuffer, payloadPos);
                if (rowIndex < 0 || rowIndex >= Limits.MAX_ROWS) {
                    throw new XlsbException("Invalid row index " + rowIndex
                            + " (max " + Limits.MAX_ROWS + ")");
                }
                if (rowIndex >= endRow) {
                    flushRangeRow(out, row, maxCol);
                    return endRow;
                }
                flushRangeRow(out, row, maxCol);
                row = null;
                maxCol = -1;
                if (out != null && rowIndex >= startRow) {
                    row = new CellData[rangeColumnCount(payloadPos, recordSize)];
                }
            } else if (row != null && isCellRecord(recordType)) {
                int col = VarIntReader.readIntLE(rangeBuffer, payloadPos);
                if (col >= 0 && col < Limits.MAX_COLUMNS) {
                    row = growRangeRow(row, col + 1);
                    parseRangeCell(recordType, payloadPos, recordSize, row);
                    if (col > maxCol) {
                        maxCol = col;
                    }
                }
            }

            rangePos = payloadPos + recordSize;

            if (recordType == Biff12RecordType.BrtEndSheetData) {
                flushRangeRow(out, row, maxCol);
                return -1;
            }
        }
    }

    /** 只前进游标直到 endRow，不构造单元格对象。 */
    public int skipTo(int endRow) throws IOException {
        return readRange(0, endRow, null);
    }

    private void flushRangeRow(List<CellData[]> out, CellData[] row, int maxCol) {
        if (out == null || row == null) {
            return;
        }
        if (maxCol >= 0) {
            int length = maxCol + 1;
            out.add(length == row.length ? row : Arrays.copyOf(row, length));
        } else {
            out.add(new CellData[0]);
        }
    }

    /** 根据行头的 span 信息计算列数，用于精确预分配。 */
    private int rangeColumnCount(int payloadPos, int recordSize) {
        int columnCount = 16;
        if (recordSize >= 17) {
            int numSpans = VarIntReader.readIntLE(rangeBuffer, payloadPos + 13);
            if (numSpans > 0 && recordSize >= 17 + numSpans * 8) {
                int lastSpanOffset = payloadPos + 17 + (numSpans - 1) * 8;
                int lastCol = VarIntReader.readIntLE(rangeBuffer, lastSpanOffset + 4);
                if (lastCol >= 0 && lastCol < 16_384) {
                    columnCount = lastCol + 1;
                }
            }
        }
        return Math.max(1, columnCount);
    }

    private CellData[] growRangeRow(CellData[] row, int required) {
        if (required <= row.length) {
            return row;
        }
        int capacity = row.length;
        while (capacity < required) {
            capacity = capacity < 64 ? capacity * 2 : capacity + (capacity >> 1);
        }
        return Arrays.copyOf(row, capacity);
    }

    private static boolean isCellRecord(int recordType) {
        switch (recordType) {
            case Biff12RecordType.BrtCellRk:
            case Biff12RecordType.BrtCellReal:
            case Biff12RecordType.BrtCellSt:
            case Biff12RecordType.BrtCellBool:
            case Biff12RecordType.BrtCellBlank:
            case Biff12RecordType.BrtCellIsst:
                return true;
            default:
                return false;
        }
    }

    private void parseRangeCell(int recordType, int payloadPos, int recordSize, CellData[] row) {
        int col = VarIntReader.readIntLE(rangeBuffer, payloadPos);
        if (col < 0) {
            return;
        }
        switch (recordType) {
            case Biff12RecordType.BrtCellRk:
                if (recordSize >= 12) {
                    int rkValue = VarIntReader.readIntLE(rangeBuffer, payloadPos + 8);
                    setRangeCell(row, col, CellData.number(VarIntReader.decodeRk(rkValue)));
                }
                break;
            case Biff12RecordType.BrtCellReal:
                if (recordSize >= 16) {
                    double value = VarIntReader.readDoubleLE(rangeBuffer, payloadPos + 8);
                    setRangeCell(row, col, CellData.number(value));
                }
                break;
            case Biff12RecordType.BrtCellSt:
                if (recordSize >= 12) {
                    int cch = VarIntReader.readIntLE(rangeBuffer, payloadPos + 8);
                    if (cch > 0 && cch <= (recordSize - 12) / 2) {
                        String text = new String(rangeBuffer, payloadPos + 12,
                                cch * 2, StandardCharsets.UTF_16LE);
                        setRangeCell(row, col, CellData.text(text));
                    } else {
                        setRangeCell(row, col, CellData.text(""));
                    }
                }
                break;
            case Biff12RecordType.BrtCellBool:
                if (recordSize >= 9) {
                    setRangeCell(row, col, CellData.bool(rangeBuffer[payloadPos + 8] != 0));
                }
                break;
            case Biff12RecordType.BrtCellBlank:
                setRangeCell(row, col, CellData.blank());
                break;
            case Biff12RecordType.BrtCellIsst:
                if (recordSize >= 12) {
                    int sstIndex = VarIntReader.readIntLE(rangeBuffer, payloadPos + 8);
                    if (sstIndex >= 0 && sstIndex < sst.size()) {
                        String value = sst.getString(sstIndex);
                        setRangeCell(row, col, CellData.text(value != null ? value : ""));
                    }
                }
                break;
            default:
                break;
        }
    }

    private void setRangeCell(CellData[] row, int col, CellData value) {
        if (col >= 0 && col < row.length) {
            row[col] = value;
        }
    }

    private boolean ensureRange(int required) throws IOException {
        if (rangeLength - rangePos >= required) {
            return true;
        }
        if (rangePos > 0) {
            int remaining = rangeLength - rangePos;
            if (remaining > 0) {
                System.arraycopy(rangeBuffer, rangePos, rangeBuffer, 0, remaining);
            }
            rangeLength = remaining;
            rangePos = 0;
        }
        if (rangeBuffer.length > MAX_RANGE_BUFFER && rangeLength < MAX_RANGE_BUFFER) {
            int target = Math.max(INITIAL_RANGE_BUFFER, rangeLength);
            rangeBuffer = Arrays.copyOf(rangeBuffer, target);
        }
        if (required > rangeBuffer.length) {
            if (required > Limits.MAX_RECORD_SIZE + 6) {
                throw new IOException("Requested BIFF12 record buffer " + required
                        + " exceeds hard limit " + Limits.MAX_RECORD_SIZE);
            }
            int capacity = rangeBuffer.length;
            while (capacity < required) {
                int grown = capacity < 65536 ? capacity * 2 : capacity + (capacity >> 1);
                if (grown <= capacity || grown > Limits.MAX_RECORD_SIZE + 6) {
                    capacity = required;
                    break;
                }
                capacity = grown;
            }
            rangeBuffer = Arrays.copyOf(rangeBuffer, capacity);
        }
        int zeroReads = 0;
        while (rangeLength < required && !rangeEof) {
            int read = inputStream.read(rangeBuffer, rangeLength, rangeBuffer.length - rangeLength);
            if (read < 0) {
                rangeEof = true;
            } else if (read == 0) {
                zeroReads++;
                if (zeroReads > 16) {
                    throw new IOException("InputStream made no progress while reading worksheet record");
                }
            } else {
                zeroReads = 0;
                rangeLength += read;
            }
        }
        return rangeLength >= required;
    }

    public void readRows(RowHandler handler) throws IOException {
        try {
            new RecordStreamReader(inputStream).readAll(
                    (recordType, buffer, offset, length) -> processRecord(recordType, buffer, offset, length, handler));
            
            // 结束最后一行
            if (currentRow >= 0 && currentHandler != null) {
                currentHandler.onRowEnd(currentRow);
            }
        } catch (BatchCompleteException e) {
            // 正常结束，读取到目标行数
            if (currentRow >= 0 && currentHandler != null) {
                currentHandler.onRowEnd(currentRow);
            }
        }
    }
    
    private void processRecord(int recordType, byte[] buffer, int offset, int length, RowHandler handler)
            throws IOException {
        try {
            switch (recordType) {
                case Biff12RecordType.BrtRowHdr:
                    handleBrtRowHdr(buffer, offset, length, handler);
                    break;
                    
                case Biff12RecordType.BrtCellRk:
                    handleBrtCellRk(buffer, offset, length, handler);
                    break;
                    
                case Biff12RecordType.BrtCellReal:
                    handleBrtCellReal(buffer, offset, length, handler);
                    break;
                    
                case Biff12RecordType.BrtCellSt:
                    handleBrtCellSt(buffer, offset, length, handler);
                    break;
                    
                case Biff12RecordType.BrtCellBool:
                    handleBrtCellBool(buffer, offset, length, handler);
                    break;
                    
                case Biff12RecordType.BrtCellBlank:
                    handleBrtCellBlank(buffer, offset, length, handler);
                    break;
                    
                case Biff12RecordType.BrtCellIsst:
                    handleBrtCellIsst(buffer, offset, length, handler);
                    break;
                default:
                    break;
            }
        } catch (BatchCompleteException e) {
            throw e;
        } catch (RuntimeException e) {
            // 单条坏记录不影响后续记录；与既有兼容行为保持一致。
        }
    }
    
    @Override
    public void close() throws IOException {
        inputStream.close();
    }
}
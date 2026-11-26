package cn.itcraft.jxlsb.format;

import cn.itcraft.jxlsb.api.CellData;
import cn.itcraft.jxlsb.format.VarIntReader;
import cn.itcraft.jxlsb.data.CellType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class SheetParser implements AutoCloseable {
    
    private static final Logger log = LoggerFactory.getLogger(SheetParser.class);
    
    private final InputStream inputStream;
    private final SharedStringsTable sst;
    private final List<CellInfo> cells = new ArrayList<>();
    private final List<MergeCell> mergeCells = new ArrayList<>();
    private int maxRow = -1;
    private int maxCol = -1;
    private int currentRow = -1;
    
    public static final class CellInfo {
        public final int row;
        public final int col;
        public final CellData data;
        public final int styleIndex;
        
        CellInfo(int row, int col, CellData data, int styleIndex) {
            this.row = row;
            this.col = col;
            this.data = data;
            this.styleIndex = styleIndex;
        }
    }
    
    public static final class MergeCell {
        public final int rowFirst;
        public final int rowLast;
        public final int colFirst;
        public final int colLast;
        
        MergeCell(int rowFirst, int rowLast, int colFirst, int colLast) {
            this.rowFirst = rowFirst;
            this.rowLast = rowLast;
            this.colFirst = colFirst;
            this.colLast = colLast;
        }
        
        public boolean contains(int row, int col) {
            return row >= rowFirst && row <= rowLast && col >= colFirst && col <= colLast;
        }
    }
    
    public SheetParser(InputStream inputStream, SharedStringsTable sst) {
        this.inputStream = inputStream;
        this.sst = sst;
    }
    
    public List<CellInfo> parse() throws IOException {
        new RecordStreamReader(inputStream).readAll(this::processRecord);
        return cells;
    }
    
    @Override
    public void close() throws IOException {
        inputStream.close();
    }
    
    public int getMaxRow() { return maxRow; }
    public int getMaxCol() { return maxCol; }
    public List<MergeCell> getMergeCells() { return mergeCells; }
    
    private void processRecord(int recordType, byte[] buffer, int offset, int size) throws IOException {
        try {
            switch (recordType) {
                case Biff12RecordType.BrtRowHdr:
                    if (size >= 4) {
                        currentRow = VarIntReader.readIntLE(buffer, offset);
                        if (currentRow >= 0 && currentRow < Limits.MAX_ROWS) {
                            maxRow = Math.max(maxRow, currentRow);
                        }
                    }
                    break;
                
                case Biff12RecordType.BrtCellIsst:
                    handleCellIsst(buffer, offset, size, currentRow);
                    break;
                
                case Biff12RecordType.BrtCellSt:
                    handleCellSt(buffer, offset, size, currentRow);
                    break;
                
                case Biff12RecordType.BrtCellReal:
                    handleCellReal(buffer, offset, size, currentRow);
                    break;
                
                case Biff12RecordType.BrtCellRk:
                    handleCellRk(buffer, offset, size, currentRow);
                    break;
                
                case Biff12RecordType.BrtCellBool:
                    handleCellBool(buffer, offset, size, currentRow);
                    break;
                
                case Biff12RecordType.BrtCellBlank:
                    if (size >= 4) {
                        int col = VarIntReader.readIntLE(buffer, offset);
                        if (isValidColumn(col)) {
                            maxCol = Math.max(maxCol, col);
                        }
                    }
                    break;
                
                case Biff12RecordType.BrtMergeCell:
                    handleMergeCell(buffer, offset, size);
                    break;
                default:
                    break;
            }
        } catch (RuntimeException e) {
            log.warn("Failed to process record type {}: {}", recordType, e.getMessage());
        }
    }
    
    private void handleCellIsst(byte[] buffer, int offset, int size, int row) {
        if (size < 12) return;
        int col = VarIntReader.readIntLE(buffer, offset);
        int styleIndex = readStyleIndex(buffer, offset);
        int sstIdx = VarIntReader.readIntLE(buffer, offset + 8);
        if (!isValidColumn(col)) return;
        String text = sstIdx >= 0 && sstIdx < sst.size() ? sst.getString(sstIdx) : null;
        if (text != null) {
            cells.add(new CellInfo(row, col, CellData.text(text), styleIndex));
            maxCol = Math.max(maxCol, col);
        }
    }
    
    private void handleCellSt(byte[] buffer, int offset, int size, int row) {
        if (size < 12) return;
        int col = VarIntReader.readIntLE(buffer, offset);
        int styleIndex = readStyleIndex(buffer, offset);
        int cch = VarIntReader.readIntLE(buffer, offset + 8);
        if (!isValidColumn(col)) return;
        if (cch > 0 && cch <= (size - 12) / 2) {
            String text = new String(buffer, offset + 12, cch * 2,
                    java.nio.charset.StandardCharsets.UTF_16LE);
            cells.add(new CellInfo(row, col, CellData.text(text), styleIndex));
            maxCol = Math.max(maxCol, col);
        }
    }
    
    private void handleCellReal(byte[] buffer, int offset, int size, int row) {
        if (size < 16) return;
        int col = VarIntReader.readIntLE(buffer, offset);
        int styleIndex = readStyleIndex(buffer, offset);
        double value = VarIntReader.readDoubleLE(buffer, offset + 8);
        if (!isValidColumn(col)) return;
        cells.add(new CellInfo(row, col, CellData.number(value), styleIndex));
        maxCol = Math.max(maxCol, col);
    }
    
    private void handleCellRk(byte[] buffer, int offset, int size, int row) {
        if (size < 12) return;
        int col = VarIntReader.readIntLE(buffer, offset);
        int styleIndex = readStyleIndex(buffer, offset);
        int rkValue = VarIntReader.readIntLE(buffer, offset + 8);
        if (!isValidColumn(col)) return;
        double value = VarIntReader.decodeRk(rkValue);
        cells.add(new CellInfo(row, col, CellData.number(value), styleIndex));
        maxCol = Math.max(maxCol, col);
    }
    
    private void handleCellBool(byte[] buffer, int offset, int size, int row) {
        if (size < 9) return;
        int col = VarIntReader.readIntLE(buffer, offset);
        int styleIndex = readStyleIndex(buffer, offset);
        boolean value = buffer[offset + 8] != 0;
        if (!isValidColumn(col)) return;
        cells.add(new CellInfo(row, col, CellData.bool(value), styleIndex));
        maxCol = Math.max(maxCol, col);
    }
    
    private void handleMergeCell(byte[] buffer, int offset, int size) {
        if (size < 16) return;
        int rowFirst = VarIntReader.readIntLE(buffer, offset);
        int rowLast = VarIntReader.readIntLE(buffer, offset + 4);
        int colFirst = VarIntReader.readIntLE(buffer, offset + 8);
        int colLast = VarIntReader.readIntLE(buffer, offset + 12);
        mergeCells.add(new MergeCell(rowFirst, rowLast, colFirst, colLast));
        maxRow = Math.max(maxRow, rowLast);
        maxCol = Math.max(maxCol, colLast);
    }
    
    private static boolean isValidColumn(int col) {
        return col >= 0 && col < Limits.MAX_COLUMNS;
    }
    
    private int readStyleIndex(byte[] buffer, int offset) {
        if (offset + 7 > buffer.length) return 0;
        return (buffer[offset + 4] & 0xFF) |
               ((buffer[offset + 5] & 0xFF) << 8) |
               ((buffer[offset + 6] & 0xFF) << 16);
    }
    
}
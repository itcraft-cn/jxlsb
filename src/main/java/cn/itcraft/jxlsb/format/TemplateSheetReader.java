package cn.itcraft.jxlsb.format;

import cn.itcraft.jxlsb.format.VarIntReader;
import java.io.InputStream;
import java.io.IOException;

public final class TemplateSheetReader {
    
    private final InputStream inputStream;
    private final SharedStringsTable sst;
    private int maxColumn = -1;
    private int maxRow = -1;
    private boolean analyzed = false;
    
    public TemplateSheetReader(InputStream inputStream, SharedStringsTable sst) {
        this.inputStream = inputStream;
        this.sst = sst;
    }
    
    public int getColumnCount() throws IOException {
        if (!analyzed) {
            analyzeSheet();
        }
        return Math.max(1, maxColumn + 1);
    }
    
    public int getRowCount() throws IOException {
        if (!analyzed) {
            analyzeSheet();
        }
        return maxRow + 1;
    }
    
    private void analyzeSheet() throws IOException {
        try (RecordStreamReader reader = new RecordStreamReader(inputStream)) {
            reader.readAll((recordType, buffer, offset, length) -> {
                switch (recordType) {
                    case Biff12RecordType.BrtRowHdr:
                        handleBrtRowHdr(buffer, offset, length);
                        break;
                    
                    case Biff12RecordType.BrtCellRk:
                    case Biff12RecordType.BrtCellReal:
                    case Biff12RecordType.BrtCellSt:
                    case Biff12RecordType.BrtCellBool:
                    case Biff12RecordType.BrtCellBlank:
                    case Biff12RecordType.BrtCellIsst:
                        handleCell(buffer, offset, length);
                        break;
                    default:
                        break;
                }
            });
        }
        analyzed = true;
    }
    
    private void handleBrtRowHdr(byte[] buffer, int offset, int size) {
        if (size < 4) return;
        int row = VarIntReader.readIntLE(buffer, offset);
        if (row < 0 || row >= Limits.MAX_ROWS) return;
        maxRow = Math.max(maxRow, row);
    }
    
    private void handleCell(byte[] buffer, int offset, int size) {
        if (size < 4) return;
        int col = VarIntReader.readIntLE(buffer, offset);
        if (col < 0 || col >= Limits.MAX_COLUMNS) return;
        maxColumn = Math.max(maxColumn, col);
    }
}
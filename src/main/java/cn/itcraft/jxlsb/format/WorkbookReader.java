package cn.itcraft.jxlsb.format;

import cn.itcraft.jxlsb.container.SheetInfo;
import cn.itcraft.jxlsb.format.VarIntReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public final class WorkbookReader implements AutoCloseable {
    
    private final InputStream inputStream;
    
    public WorkbookReader(InputStream inputStream) {
        this.inputStream = inputStream;
    }
    
    public List<SheetInfo> parseSheetList() throws IOException {
        final List<SheetInfo> sheets = new ArrayList<>();
        new RecordStreamReader(inputStream).readAll((recordType, buffer, offset, length) -> {
            if (recordType == Biff12RecordType.BrtBundleSh) {
                SheetInfo info = parseBrtBundleSh(buffer, offset, length);
                if (info != null) {
                    sheets.add(info);
                }
            }
        });
        return sheets;
    }
    
    private SheetInfo parseBrtBundleSh(byte[] buffer, int offset, int size) {
        if (size < 8) {
            return null;
        }
        int pos = offset;
        int hsState = VarIntReader.readIntLE(buffer, pos);
        pos += 4;
        
        int iTabId = VarIntReader.readIntLE(buffer, pos);
        pos += 4;
        
        int end = offset + size;
        String relId = readXLWideString(buffer, pos, end);
        pos += 4 + relId.length() * 2;
        
        String name = readXLWideString(buffer, pos, end);
        
        return new SheetInfo(name, iTabId, relId);
    }
    
    private String readXLWideString(byte[] buffer, int offset, int end) {
        if (offset < 0 || offset + 4 > end) {
            return "";
        }
        int length = VarIntReader.readIntLE(buffer, offset);
        if (length <= 0) {
            return "";
        }
        int available = end - (offset + 4);
        int byteLength = length * 2;
        if (byteLength > available) {
            byteLength = available & ~1;
        }
        if (byteLength <= 0) {
            return "";
        }
        return new String(buffer, offset + 4, byteLength,
                java.nio.charset.StandardCharsets.UTF_16LE);
    }
    
    @Override
    public void close() throws IOException {
        inputStream.close();
    }
}
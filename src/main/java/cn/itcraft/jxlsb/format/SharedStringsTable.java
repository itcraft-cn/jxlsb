package cn.itcraft.jxlsb.format;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.ArrayList;
import java.util.List;

public final class SharedStringsTable {
    
    private static final byte[] SST_FLAGS_ZERO = {0};
    
    private final List<String> strings = new ArrayList<>();
    private final ConcurrentHashMap<String, Integer> indexMap = new ConcurrentHashMap<>(1024);
    private final AtomicInteger totalCount = new AtomicInteger(0);
    
    public int addString(String str) {
        totalCount.incrementAndGet();
        synchronized (this) {
            return indexMap.computeIfAbsent(str, k -> {
                int newIndex = strings.size();
                strings.add(k);
                return newIndex;
            });
        }
    }
    
    public int getCount() {
        return strings.size();
    }
    
    public int getTotalCount() {
        return totalCount.get();
    }
    
    public String getString(int index) {
        return strings.get(index);
    }
    
    public int size() {
        return strings.size();
    }
    
    /**
     * 从sharedStrings.bin加载字符串表
     * 
     * @param inputStream sharedStrings.bin输入流
     * @throws IOException IO异常
     */
    public void load(InputStream inputStream) throws IOException {
        try (RecordStreamReader reader = new RecordStreamReader(inputStream)) {
            reader.readAll((recordType, buffer, offset, length) -> {
                if (recordType == Biff12RecordType.BrtSSTItem) {
                    strings.add(parseSSTItem(buffer, offset, length));
                }
            });
        }
    }
    
    private String parseSSTItem(byte[] buffer, int offset, int size) {
        // RichStr = flags(1) + XLWideString(cch(4) + UTF-16LE 字符)
        if (size < 5) {
            return "";
        }
        int strOffset = offset + 1;
        int length = VarIntReader.readIntLE(buffer, strOffset);
        if (length <= 0) {
            return "";
        }
        int availableChars = (size - 5) / 2;
        if (length > availableChars) {
            length = availableChars;
        }
        if (length == 0) {
            return "";
        }
        return new String(buffer, strOffset + 4, length * 2, StandardCharsets.UTF_16LE);
    }
    
    public byte[] toBiff12Bytes() throws IOException {
        Biff12Writer w = new Biff12Writer();
        
        // BrtBeginSst
        // 结构：cTotals(4) + cUnique(4)
        w.writeRecordHeader(Biff12RecordType.BrtBeginSst, 8);
        w.writeIntLE(totalCount.get());
        w.writeIntLE(strings.size());
        
        // BrtSSTItem records
        for (String str : strings) {
            writeBrtSSTItem(w, str);
        }
        
        // BrtEndSst
        w.writeEmptyRecord(Biff12RecordType.BrtEndSst);
        
        return w.toByteArray();
    }
    
    /**
     * 写入BrtSSTItem记录
     * 结构：RichStr = flags(1) + XLWideString
     */
    private void writeBrtSSTItem(Biff12Writer w, String str) throws IOException {
        int strLen = str.length();
        int recordSize = 1 + 4 + strLen * 2;  // flags(1) + 字符数(4) + UTF-16LE字符
        
        w.writeRecordHeader(Biff12RecordType.BrtSSTItem, recordSize);
        
        // RichStr flags (1 byte): fRichStr=0, fExtStr=0
        w.writeBytes(SST_FLAGS_ZERO);
        
        // XLWideString
        w.writeXLWideString(str);
    }
}
package cn.itcraft.jxlsb.api;

import cn.itcraft.jxlsb.container.*;
import cn.itcraft.jxlsb.container.SheetInfo;
import cn.itcraft.jxlsb.format.*;
import cn.itcraft.jxlsb.data.CellType;
import java.nio.file.Path;
import java.io.*;
import java.util.*;

/**
 * XLSB文件流式读取器
 * 
 * <p>提供三种API风格：
 * <ul>
 *   <li>forEachSheet：遍历所有Sheet</li>
 *   <li>forEachRow：流式处理，回调方式</li>
 *   <li>readRows：分页读取，批量返回List/Array</li>
 * </ul>
 * 
 * @author AI架构师
 * @since 1.0.0
 */
public final class XlsbReader implements AutoCloseable {
    
    private final XlsbContainerReader containerReader;
    private final SharedStringsTable sst;
    private final Map<Integer, PageCursor> pageCursors = new HashMap<>();

    /** 分页游标：保持 sheet 流与解析位置，顺序分页时无需从头重扫。 */
    private static final class PageCursor {
        private final SheetReader reader;
        private int nextRow;

        private PageCursor(SheetReader reader) {
            this.reader = reader;
        }
    }
    
    private XlsbReader(Path path) throws IOException {
        this.containerReader = new XlsbContainerReader(path);
        this.sst = loadSharedStringsTable();
    }
    
    private SharedStringsTable loadSharedStringsTable() throws IOException {
        SharedStringsTable table = new SharedStringsTable();
        
        if (containerReader.hasSharedStrings()) {
            try (InputStream stream = containerReader.getSharedStringsStream()) {
                table.load(stream);
            }
        }
        
        return table;
    }
    
    public List<SheetInfo> getSheetInfos() throws IOException {
        return containerReader.getSheetInfos();
    }
    
    public void forEachSheet(SheetConsumer consumer) throws Exception {
        List<SheetInfo> sheets = getSheetInfos();
        
        for (int i = 0; i < sheets.size(); i++) {
            SheetInfo info = sheets.get(i);
            
            try (SheetReader reader = new SheetReader(containerReader.getSheetStream(i), sst)) {
                consumer.accept(info, reader);
            }
        }
    }
    
    public void forEachRow(int sheetIndex, RowConsumer consumer) throws IOException {
        try (SheetReader reader = getSheetReader(sheetIndex)) {
            reader.readRows(new RowHandler() {
                private int currentRow = -1;
                
                @Override
                public void onRowStart(int rowIndex, int columnCount) {
                    currentRow = rowIndex;
                    consumer.onRowStart(rowIndex);
                }
                
                @Override
                public void onCellNumber(int row, int col, double value) {
                    consumer.onCell(row, col, CellData.number(value));
                }
                
                @Override
                public void onCellText(int row, int col, String value) {
                    consumer.onCell(row, col, CellData.text(value));
                }
                
                @Override
                public void onCellBoolean(int row, int col, boolean value) {
                    consumer.onCell(row, col, CellData.bool(value));
                }
                
                @Override
                public void onCellBlank(int row, int col) {
                    consumer.onCell(row, col, CellData.blank());
                }
                
                @Override
                public void onCellDate(int row, int col, double excelDate) {
                    consumer.onCell(row, col, CellData.date((long)excelDate));
                }
                
                @Override
                public void onRowEnd(int rowIndex) {
                    consumer.onRowEnd(rowIndex);
                }
            });
        }
    }
    
    /**
     * 分页读取行数据（List形式）
     * 
     * <p>适合场景：批量处理、分页加载
     * 
     * @param sheetIndex Sheet索引（从0开始）
     * @param startRow 起始行号（从0开始）
     * @param batchSize 批量大小
     * @return 行数据列表，每行为CellData数组。如果无数据返回空列表。
     */
    public List<CellData[]> readRows(int sheetIndex, int startRow, int batchSize) throws IOException {
        if (batchSize <= 0) {
            return new ArrayList<>();
        }
        if (startRow < 0) {
            throw new IllegalArgumentException("startRow must not be negative: " + startRow);
        }
        if (startRow >= Limits.MAX_ROWS) {
            return new ArrayList<>();
        }
        // 用 long 计算结束行，避免 startRow + batchSize 溢出，并按 Excel 行上限截断。
        int endRow = (int) Math.min((long) startRow + batchSize, Limits.MAX_ROWS);

        PageCursor cursor = pageCursors.get(sheetIndex);
        // 仅支持向前续读；回退或首次读取时重建游标
        if (cursor == null || startRow < cursor.nextRow) {
            closeCursor(sheetIndex);
            cursor = new PageCursor(getSheetReader(sheetIndex));
            pageCursors.put(sheetIndex, cursor);
        }

        // 跳过中间行时不构造 CellData，只前进解析位置
        if (startRow > cursor.nextRow) {
            int skipped = cursor.reader.skipTo(startRow);
            if (skipped < 0) {
                cursor.nextRow = Integer.MAX_VALUE;
                return new ArrayList<>();
            }
            cursor.nextRow = skipped;
        }

        List<CellData[]> result = new ArrayList<>(Math.min(batchSize, 1024));
        int next = cursor.reader.readRange(startRow, endRow, result);
        cursor.nextRow = next < 0 ? Integer.MAX_VALUE : next;
        return result;
    }
    
    /**
     * 分页读取行数据（数组形式）
     * 
     * @param sheetIndex Sheet索引
     * @param startRow 起始行号
     * @param batchSize 批量大小
     * @return 行数据数组
     */
    public CellData[][] readRowsAsArray(int sheetIndex, int startRow, int batchSize) throws IOException {
        List<CellData[]> list = readRows(sheetIndex, startRow, batchSize);
        return list.toArray(new CellData[0][]);
    }
    
    private SheetReader getSheetReader(int sheetIndex) throws IOException {
        return new SheetReader(containerReader.getSheetStream(sheetIndex), sst);
    }

    private void closeCursor(int sheetIndex) throws IOException {
        PageCursor cursor = pageCursors.remove(sheetIndex);
        if (cursor != null) {
            cursor.reader.close();
        }
    }
    
    @Override
    public void close() throws IOException {
        for (PageCursor cursor : pageCursors.values()) {
            try {
                cursor.reader.close();
            } catch (IOException ignored) {
                // 关闭阶段忽略单个 sheet 流的异常，继续释放资源
            }
        }
        pageCursors.clear();
        containerReader.close();
    }
    
    public static Builder builder() {
        return new Builder();
    }
    
    public static final class Builder {
        private Path path;
        
        public Builder path(Path path) {
            this.path = path;
            return this;
        }
        
        public XlsbReader build() throws IOException {
            Objects.requireNonNull(path, "Path must not be null");
            return new XlsbReader(path);
        }
    }
}
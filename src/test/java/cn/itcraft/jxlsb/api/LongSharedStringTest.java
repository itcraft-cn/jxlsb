package cn.itcraft.jxlsb.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LongSharedStringTest {

    @TempDir
    Path tempDir;

    @Test
    void readsSharedStringLargerThanEightKiB() throws Exception {
        Path file = tempDir.resolve("long-sst.xlsb");
        String longText = repeat('A', 5000);
        String secondText = repeat('B', 6000);

        try (XlsbWriter writer = XlsbWriter.builder().path(file).build()) {
            writer.writeBatch("Sheet1", (row, col) -> {
                if (row == 0) {
                    return CellData.text(longText);
                }
                return CellData.text(secondText);
            }, 2, 1);
        }

        // 旧实现在这里会停在 SharedStringsTable.load 的零长度 read 上空转。
        try (XlsbReader reader = XlsbReader.builder().path(file).build()) {
            List<CellData[]> rows = reader.readRows(0, 0, 2);
            assertEquals(2, rows.size());
            assertEquals(longText, rows.get(0)[0].getValue());
            assertEquals(secondText, rows.get(1)[0].getValue());
        }
    }

    private static String repeat(char ch, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            builder.append(ch);
        }
        return builder.toString();
    }
}

package cn.itcraft.jxlsb.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExcelDateSerialTest {

    @TempDir
    Path tempDir;

    @Test
    void modernDateUses1899To1900Origin() throws Exception {
        Path file = tempDir.resolve("date-modern.xlsb");
        long timestamp = Instant.parse("2024-01-01T00:00:00Z").toEpochMilli();

        try (XlsbWriter writer = XlsbWriter.builder().path(file).build()) {
            writer.writeBatch("Dates", (row, col) -> CellData.date(timestamp), 1, 1);
        }

        try (XlsbReader reader = XlsbReader.builder().path(file).build()) {
            List<CellData[]> rows = reader.readRows(0, 0, 1);
            assertEquals(1, rows.size());
            assertEquals(45292.0, number(rows.get(0)[0]), 1e-9);
        }
    }

    @Test
    void datesBefore1900MarchFollowExcelLeapBug() throws Exception {
        Path file = tempDir.resolve("date-leap-bug.xlsb");
        long[] timestamps = {
                Instant.parse("1900-01-01T00:00:00Z").toEpochMilli(),
                Instant.parse("1900-02-28T00:00:00Z").toEpochMilli(),
                Instant.parse("1900-03-01T00:00:00Z").toEpochMilli()
        };

        try (XlsbWriter writer = XlsbWriter.builder().path(file).build()) {
            writer.writeBatch("Dates", (row, col) -> CellData.date(timestamps[row]), 3, 1);
        }

        try (XlsbReader reader = XlsbReader.builder().path(file).build()) {
            List<CellData[]> rows = reader.readRows(0, 0, 3);
            assertEquals(3, rows.size());
            assertEquals(1.0, number(rows.get(0)[0]), 1e-9);
            assertEquals(59.0, number(rows.get(1)[0]), 1e-9);
            assertEquals(61.0, number(rows.get(2)[0]), 1e-9);
        }
    }

    private static double number(CellData cell) {
        return ((Number) cell.getValue()).doubleValue();
    }
}

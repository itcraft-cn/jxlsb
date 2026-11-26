package cn.itcraft.jxlsb.format;

import cn.itcraft.jxlsb.api.CellData;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReaderLimitsTest {

    @Test
    void ignoresCellColumnBeyondExcelLimitInsteadOfAllocating() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeRecord(out, Biff12RecordType.BrtRowHdr, intBytes(0));
        // cell(8) + xnum(8)，col 远大于 Excel 列上限。
        byte[] cell = new byte[16];
        putInt(cell, 0, 100_000_000);
        putInt(cell, 4, 0);
        putDouble(cell, 8, 1.0);
        writeRecord(out, Biff12RecordType.BrtCellReal, cell);
        writeRecord(out, Biff12RecordType.BrtEndSheetData, new byte[0]);

        try (SheetReader reader = new SheetReader(
                new ByteArrayInputStream(out.toByteArray()), new SharedStringsTable())) {
            List<CellData[]> rows = new ArrayList<>();
            int next = reader.readRange(0, 10, rows);
            assertEquals(-1, next);
            assertEquals(1, rows.size());
            assertEquals(0, rows.get(0).length);
        }
    }

    @Test
    void rejectsRecordSizeAboveHardLimit() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarInt(out, Biff12RecordType.BrtCellReal);
        writeVarSize(out, 0x0FFFFFFF);
        // 补足到 7 字节，确保读取器先解析记录头再校验大小。
        out.write(0);
        out.write(0);

        SheetReader reader = new SheetReader(
                new ByteArrayInputStream(out.toByteArray()), new SharedStringsTable());
        IOException error = assertThrows(IOException.class,
                () -> reader.readRange(0, 10, new ArrayList<>()));
        assertTrue(error.getMessage().contains("hard limit"));
    }

    private static void writeRecord(ByteArrayOutputStream out, int type, byte[] payload) {
        writeVarInt(out, type);
        writeVarSize(out, payload.length);
        out.write(payload, 0, payload.length);
    }

    private static byte[] intBytes(int value) {
        byte[] bytes = new byte[4];
        putInt(bytes, 0, value);
        return bytes;
    }

    private static void putInt(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value & 0xFF);
        bytes[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        bytes[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        bytes[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    private static void putDouble(byte[] bytes, int offset, double value) {
        long bits = Double.doubleToLongBits(value);
        for (int i = 0; i < 8; i++) {
            bytes[offset + i] = (byte) ((bits >>> (8 * i)) & 0xFF);
        }
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        if (value < 128) {
            out.write(value);
        } else {
            out.write((value & 0x7F) | 0x80);
            out.write((value >>> 7) & 0x7F);
        }
    }

    private static void writeVarSize(ByteArrayOutputStream out, int value) {
        int remaining = value;
        for (int i = 0; i < 4; i++) {
            int b = remaining & 0x7F;
            remaining >>>= 7;
            if (remaining != 0) {
                out.write(b | 0x80);
            } else {
                out.write(b);
                return;
            }
        }
    }
}

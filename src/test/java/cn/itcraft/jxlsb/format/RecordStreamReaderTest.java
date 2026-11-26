package cn.itcraft.jxlsb.format;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RecordStreamReaderTest {

    @Test
    void readsRecordLargerThanInitialBuffer() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeRecord(out, 6, new byte[20000]);
        writeRecord(out, 7, new byte[3]);

        final List<Integer> lengths = new ArrayList<>();
        new RecordStreamReader(new ByteArrayInputStream(out.toByteArray()))
                .readAll((type, buffer, offset, length) -> lengths.add(length));

        assertEquals(2, lengths.size());
        assertEquals(20000, lengths.get(0));
        assertEquals(3, lengths.get(1));
    }

    @Test
    void rejectsRecordDeclaringHugeSizeWithoutAllocating() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarInt(out, 5);
        writeVarSize(out, 0x0FFFFFFF);

        IOException error = assertThrows(IOException.class,
                () -> new RecordStreamReader(new ByteArrayInputStream(out.toByteArray()))
                        .readAll((type, buffer, offset, length) -> { }));
        org.junit.jupiter.api.Assertions.assertTrue(error.getMessage().contains("hard limit"));
    }

    @Test
    void failsWhenInputStreamMakesNoProgress() {
        InputStream stuck = new InputStream() {
            @Override
            public int read() {
                return 0;
            }

            @Override
            public int read(byte[] b, int off, int len) {
                return 0;
            }
        };

        assertThrows(IOException.class,
                () -> new RecordStreamReader(stuck).readAll((type, buffer, offset, length) -> { }));
    }

    private static void writeRecord(ByteArrayOutputStream out, int type, byte[] payload) {
        writeVarInt(out, type);
        writeVarSize(out, payload.length);
        out.write(payload, 0, payload.length);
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

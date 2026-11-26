package cn.itcraft.jxlsb.api;

import cn.itcraft.jxlsb.container.XlsbContainer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XlsbWriterCloseTest {

    @TempDir
    Path tempDir;

    @Test
    void closeReleasesContainerAndDeletesPartialFileWhenWritingFails() throws Exception {
        Path file = tempDir.resolve("close-failure.xlsb");
        XlsbWriter writer = XlsbWriter.builder().path(file).build();

        Field containerField = XlsbWriter.class.getDeclaredField("container");
        containerField.setAccessible(true);
        // 先完成真实容器（生成一个空 ZIP），再替换为写入必然失败的容器。
        ((XlsbContainer) containerField.get(writer)).close();

        containerField.set(writer, newFailingContainer());

        Field sheetCountField = XlsbWriter.class.getDeclaredField("sheetCount");
        sheetCountField.setAccessible(true);
        sheetCountField.setInt(writer, 1);

        IOException error = assertThrows(IOException.class, writer::close);
        assertTrue(error.getMessage().contains("simulated part write failure"));
        assertFalse(Files.exists(file), "half-written output must be deleted");
    }

    private static XlsbContainer newFailingContainer() throws Exception {
        FailingOutputStream failing = new FailingOutputStream();
        ZipOutputStream zip = new ZipOutputStream(failing);
        Constructor<XlsbContainer> constructor = XlsbContainer.class
                .getDeclaredConstructor(ZipOutputStream.class, OutputStream.class);
        constructor.setAccessible(true);
        return constructor.newInstance(zip, failing);
    }

    private static final class FailingOutputStream extends OutputStream {
        @Override
        public void write(int b) throws IOException {
            throw new IOException("simulated part write failure");
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            throw new IOException("simulated part write failure");
        }
    }
}

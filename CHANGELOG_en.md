[中文](CHANGELOG.md) | **English**

# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.3.0] - 2026-12-01

### Performance

- Write: added `ByteBufferWriter` to replace byte-by-byte buffered writes; the shared strings table
  now uses `HashMap` without `synchronized` / `ConcurrentHashMap` overhead (single writer thread)
- Read: `readRows` paging now keeps a per-sheet cursor and resumes sequentially instead of rescanning
  the whole sheet on every page
- Read: paged reads pre-size row arrays from the row header column count, reducing growth and copying

### Fixed

- Date cell serial epoch corrected to 1899-12-30, compensating for Excel's fictitious 1900-02-29
  (e.g. 2024-01-01 serial is 45292)
- Added `RecordStreamReader` for unified record reads: read-to-length, no-progress detection and a
  16 MiB per-record hard limit; SST, workbook, sheet and template reads now share this implementation
- `XlsbWriter.close()` now uses try/finally and aggregates suppressed exceptions, deleting the
  partial file when the write fails
- Record sizes and row/column indexes aligned with Excel hard limits; `rangeBuffer` falls back above
  1 MiB; `readRows` end-row computation is overflow-safe
- Default ZIP compression level changed from 1 to 6 (balance of size and speed)
- Added tests for date serials, 5000-character shared strings, oversized records, out-of-range
  rows/columns and close failure paths

### Changed

- **Build switched to a real Multi-Release JAR**: no more full classifier jars
  (`jdk8` / `jdk9plus` / `jdk25`); instead a single jar plus a `META-INF/versions/25`
  overlay (`Multi-Release: true`).
  - Base layer `src/main/java` is compiled with `release 8` for JDK 8–23 (ByteBuffer)
  - Overlay `src/main/java25` is compiled with `release 25` for JDK 25+ (Foreign Memory API)
  - The overlay replaces the base `AllocatorFactory` class: in practice versioned
    **resources** under `META-INF/versions/N` (e.g. `META-INF/services`) are not read by
    `ServiceLoader` on the classpath, so selection must use class replacement
  - `sources.jar` now uses the MR layout (overlay sources under `META-INF/versions/25`)
  - Release builds require JDK 25+; JDK 8 builds still work but contain no overlay
- Documentation: emphasized the single-threaded model and benchmark caveats; compression default
  documentation synced to 6
- Version: 1.3.0 released

## [1.2.0] - 2026-11-09

### Added

- **JDK 25 support**: Added `src/main/java25` and the `jdk25` Maven profile (`release 25`), producing
  `jxlsb-1.2.0-jdk25.jar` (classifier: `jdk25`) and `sources-jdk25`; JDK 25+ automatically uses the Foreign Memory API
- **Row/column limit overflow policy** (aligned with rxlsb): `Limits.MAX_COLUMNS = 16384`,
  `MAX_ROWS = 1048576`; `Limits.setColumnOverflow/setRowOverflow/setOverflow` with
  `OverflowBehavior.{ERROR, CUT}`; each write snapshots via `SheetLimits` and either throws
  `LimitExceededException` or truncates
- Configurable ZIP compression level: `XlsbWriter.Builder.compressionLevel(int)`, default **1**
- Requirements documents for all modules (API / format / container / data / infrastructure, plus global summary)
- Code review report (2026-05-12)
- 1M-row performance benchmark

### Fixed

- Code review fixes: reuse `decodeRk`, simplify locking, truncation warnings, magic-number constants, resource management
- Blank cells no longer emit `BrtCellBlank`
- Streaming `BrtWsDim.last_row` is now written as a placeholder and backfilled at finalize
- RK encoding now uses the standard integer form `(n << 2) | 0x02`; `decodeRk` flags aligned with
  MS-XLSB (bit1=fInt, bit0=fX100), fixing large-integer round-trips
- Template filling now honors row/column limits (dimension clipping, skipping out-of-range cells)
- Default compilation on JDK 9+ now uses `release 8` (JDK 8 still uses source/target 8), fixing
  `NoSuchMethodError` on `ByteBuffer.position(int)` when running JDK 9+-compiled classes on JDK 8

### Changed

- Documentation: added "Design Positioning" section; updated README/MANUAL dependency version to 1.2.0 and JDK description to 25+
- Build: upgraded GPG to 3.2.7; JDK profile migrated from jdk23 to jdk25
- Version: 1.2.0 released

## [1.1.0] - 2026-04-20

### Fixed

- **readRows buffer boundary bug**: Text cells (BrtCellIsst) were incorrectly skipped when reading near batch boundaries
  - Root cause: `handleBrtCellIsst` used `buffer.length` (fixed 16384) instead of `recordSize` for boundary check
  - When offset approached buffer end, text cells (col 0/1) were lost, causing NullPointerException in test
  - Fix: Use `recordSize` parameter since upper layer `processSheetBuffer` already ensures data integrity
- **SheetReader.java**: `handleBrtRowHdr` and `handleBrtCellIsst` now use `size` instead of `buffer.length`
- **VarIntReader.java**: Removed incorrect boundary checks that returned default values
- **SharedStringsTable.java**: `processBuffer` now returns processed position, `load` handles remaining data correctly

### Added

- **Java 8 compatibility**: 
  - `IoUtils.java` utility class for `readAllBytes()` replacement
  - Test files updated to use `Paths.get()` instead of `Path.of()` (Java 9+)
  - pom.xml profile mechanism for JDK23 compilation (skip in JDK8 environment)

## [1.0.0] - 2026-04-16

### Added

**Core Write Features**
- Number cell support (integer, floating-point)
- Text cell support with SST optimization
- Boolean cell support
- Date cell support (Excel date serial number)
- Blank cell support
- Cell style system (font, border, fill, alignment)
- Number format support (percentage, comma, negative red, currency, date, time)

**Write APIs**
- `writeBatch(sheetName, supplier, rowCount, columnCount)` - One-shot batch write
- `startSheet(sheetName, columnCount)` + `writeRows()` + `endSheet()` - Streaming append write
- Template-based write with `XlsbWriter.builder().template(path).path(output).build()`

**Template Fill APIs**
- `fillBatch(sheetIndex, dataList, startRow, startCol)` - Fixed position fill
- `fillAtMarker("${marker}", dataList)` - Marker lookup fill
- `startFill()` + `fillRows()` + `endFill()` - Streaming fill
- Preserve template styles, merged cells, and all content

**Read Features**
- Streaming read via `forEachRow(sheetIndex, rowConsumer)` callback
- Paginated read via `readRows(sheetIndex, offset, limit)` batch return
- Shared Strings Table (SST) support
- BIFF12 format parsing (BrtCellRk, BrtCellReal, BrtCellSt, BrtCellBool, BrtCellBlank, BrtCellIsst)

**Memory Management**
- Full off-heap memory architecture (zero GC pressure)
- ByteBufferAllocator for Java 8-22
- MemorySegmentAllocator for Java 23+ (Foreign Memory API)
- SPI-based allocator provider mechanism
- Memory pool with size-based buckets (64B/4KB/64KB/1MB/16MB)

**Multi-Release JAR**
- Three artifact variants:
  - `jxlsb-1.0.0.jar` (default, JDK 8)
  - `jxlsb-1.0.0-jdk8.jar` (classifier: jdk8, JDK 8)
  - `jxlsb-1.0.0-jdk23.jar` (classifier: jdk23, JDK 23+)
- Automatic allocator selection based on JVM version

**Performance**
- 2-3x faster than Apache POI
- 2-2.5x faster than EasyExcel
- Comparable to FastExcel in speed
- 35-50% smaller file size than XLSX
- 256KB zip buffer optimization
- SST concurrent optimization

### Performance Benchmarks

**100K rows × 10 columns:**
| Library | File Size | Write Time |
|---------|-----------|------------|
| jxlsb | 2.72 MB | 453 ms |
| FastExcel | 5.42 MB | 521 ms |
| EasyExcel | 4.21 MB | 1121 ms |
| POI | 4.16 MB | 1528 ms |

**1M rows × 10 columns:**
| Library | File Size | Write Time |
|---------|-----------|------------|
| jxlsb | 26.71 MB | 4647 ms |
| FastExcel | 55.00 MB | 4621 ms |
| EasyExcel | 42.54 MB | 9405 ms |
| POI | 42.25 MB | 8334 ms |

### Dependencies

- SLF4J API (only dependency)
- No Apache POI, no EasyExcel, no other heavy libraries

### Test Coverage

- 130 unit tests all passing
- Memory leak detection tests
- Performance comparison tests
- API integration tests
- Template fill tests

### Not Supported

- Formula cells
- Chart objects
- Conditional formatting
- Macro/VBA
- Footer template preservation (only header template supported)

### Code Quality

- P0-P2 issues resolved from code review
- Pattern pre-compiled for XML template replacement
- AutoCloseable implementation for resource management
- serialVersionUID added for exception classes
- EncryptionUtils extracted to eliminate code duplication

### Documentation

- README.md (Chinese) / README_en.md (English)
- CHANGELOG.md (Chinese) / CHANGELOG_en.md (English)
- MANUAL.md (Chinese) / MANUAL_en.md (English)
- AGENTS.md (project guide)
- MEMORY.md (local development notes, not tracked)
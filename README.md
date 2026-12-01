**中文** | [English](README_en.md)

# jxlsb - Java XLSB 库

纯Java实现的XLSB（Excel Binary Workbook）格式读写库。

> **线程模型（重要）**：本库是**单线程库**，不提供内部锁或线程池。`XlsbWriter` / `XlsbReader` 实例不是线程安全的，请勿在多个线程间并发共享；需要并行写入时，按线程创建独立实例和独立输出文件。文中性能数据均为**单线程**测量结果。

## 设计定位

本库的出发点始终明确：**做高性能的数据输出（写入）**。读取最初只是为了读模板；但读一旦做了，高性能读也就顺理成章地成为同一内核的自然延伸。

站在这个窄应用视角看，XLSX 其实并不需要——XLSB 已经非常能打。

## 聚焦场景

本库的适用范围只有两类场景，其余不做承诺。

**一、数据导出。** 把内存中的数据，或来自数据库游标、文件、消息流的数据写成 XLSB。特征是行数大、列数固定、样式少，对耗时与内存敏感。对应能力：批量写入、流式写入、压缩级别可调、行列上限策略。

**二、基于模板的数据导出。** 业务方在 Excel/WPS 里维护模板，模板带表头、样式、合并单元格与固定列宽；代码只在约定位置填数，其余内容原样保留。对应能力：读取模板、坐标填充、标记填充、流式填充。

不服务的场景：公式计算、图表、图片、条件格式、数据透视、宏/VBA、服务端交互式编辑。它们需要公式引擎、绘图模型或运行时解释器，与"把数据搬进文件"是两种产品。

判据很简单：需求是"生成一张给人看、或再回到 Excel 里加工的表"，本库合适；需求是"在服务端读写任意 Excel 文件并保留全部特性"，应选择完整实现。

## 特性

- **零依赖**：仅依赖SLF4J，无需POI等重型库
- **堆外内存**：全量堆外内存架构，零GC压力
- **高性能**：比POI快3x，比EasyExcel快2.5x，文件小35-50%
- **企业级**：Java 8+支持，Multi-Release JAR（Java 25+自动使用Foreign Memory API）
- **行列上限策略**：16384 列 × 1048576 行，`Error` / `Cut` 可选，超限可控
- **压缩级别可调**：ZIP 压缩 0-9，默认 6（体积与速度均衡）

> **企业级功能**（加密、水印）详见 [商业版对比](docs/opensource-vs-commercial.md)

## 性能数据

**100K行 × 10列：**

| 库 | 文件大小 | 写入时间 | 格式 |
|---|---|---|---|
| **jxlsb** | **2.75 MB** | **354 ms** | XLSB |
| FastExcel | 5.42 MB | 560 ms | XLSX |
| EasyExcel | 4.18 MB | 1039 ms | XLSX |
| POI | 4.15 MB | 1571 ms | XLSX |

> 测量环境：JDK 27、单线程、默认压缩级别 6；1M 数据来自 1.2.0 基准，仅作量级参考。

**1M行 × 10列：**

| 库 | 文件大小 | 写入时间 | 格式 |
|---|---|---|---|
| **jxlsb** | **26.71 MB** | **4647 ms** | XLSB |
| FastExcel | 55.00 MB | 4621 ms | XLSX |
| EasyExcel | 42.54 MB | 9405 ms | XLSX |
| POI | 42.25 MB | 8334 ms | XLSX |

## API 场景适配

### 写入 API

| API | 适用场景 | 数据来源 | 内存压力 | 示例 |
|---|---|---|---|---|
| **writeBatch** | 计算报表、内存数据导出 | 内存已有 / 实时计算 | 无 | 函数式一次性写入 |
| **startSheet + writeRows + endSheet** | 数据库分页查询、大文件流式处理 | DB分页 / 文件流 | 低 | 分批追加写入 |
| **template + fillBatch/fillAtMarker** | 模板填充、报表生成 | 模板 + 数据 | 无 | 保留模板样式 |

### 模板填充 API

基于XLSB模板填充数据，保留模板所有内容（样式、合并单元格等）：

```java
// 创建模板填充Writer
XlsbWriter writer = XlsbWriter.builder()
    .template(Paths.get("template.xlsb"))  // 模板路径
    .path(Paths.get("output.xlsb"))        // 输出路径
    .build();

// 方式1: 固定位置填充
List<List<Object>> data = Arrays.asList(
    Arrays.asList("张三", "北京", 25, "男"),
    Arrays.asList("李四", "上海", 30, "女")
);
writer.fillBatch(0, data, 4, 2);  // sheetIndex, dataList, startRow, startCol

// 方式2: 标记查找填充
writer.fillAtMarker("${data}", data);  // 查找${data}标记位置填充

// 方式3: 流式填充
writer.startFill(0, 12, 8);
writer.fillRows(batch1);
writer.fillRows(batch2);
writer.endFill();

writer.close();
```

**模板支持范围**：
- ✅ 保留模板所有内容：styles.bin、theme、静态文本等
- ✅ 保留单元格样式：字体、边框、填充、对齐
- ✅ 保留合并单元格
- ✅ 支持标记查找填充（如`${data}`）
- ⚠️ **仅支持表头模板**：数据从指定位置向下填充，不支持头尾都有模板
- ❌ 不支持尾部模板：填充数据后无法保留底部静态内容

### 行列上限与压缩级别

```java
import cn.itcraft.jxlsb.format.Limits;

// 列超限截断、行超限报错（全局配置，操作开始时快照）
Limits.setOverflow(Limits.OverflowBehavior.CUT, Limits.OverflowBehavior.ERROR);

// 压缩级别 0-9，默认 6（体积与速度均衡）
XlsbWriter writer = XlsbWriter.builder()
    .path(Paths.get("output.xlsb"))
    .compressionLevel(6)
    .build();
```

- `Limits.MAX_COLUMNS = 16384`、`Limits.MAX_ROWS = 1048576`
- 超限行为：`ERROR` 抛 `LimitExceededException`，`CUT` 静默截断
- 批量写、流式写、模板填充统一受同一策略约束

### 读取 API

| API | 适用场景 | 数据量 | 示例 |
|---|---|---|---|
| **forEachRow** | 流式处理、数据清洗 | 任意 | 回调处理每行 |
| **readRows** | 分页读取、批量处理 | 大文件 | List/Array批量返回 |

### 场景选择指南

**写入场景**：

```java
// 场景1: 内存数据导出（推荐 writeBatch）
List<Product> products = cache.getAll(); // 已在内存
writer.writeBatch("Products", (row, col) -> toCell(products.get(row), col), products.size(), 5);

// 场景2: 数据库分页导出（推荐 writeRows 流式追加）
writer.startSheet("Orders", 5);
int offset = 0;
while (true) {
    List<Order> batch = db.query(offset, 1000); // 分页查询，避免OOM
    if (batch.isEmpty()) break;
    writer.writeRows(batch, offset, (order, col) -> toCell(order, col));
    offset += batch.size();
}
writer.endSheet();
```

**读取场景**：

```java
// 场景1: 流式处理（推荐 forEachRow）
reader.forEachRow(0, new RowConsumer() {
    void onCell(int row, int col, CellData data) {
        // 直接处理，无需存储
        processCell(data);
    }
});

// 场景2: 分页批量处理（推荐 readRows）
int offset = 0;
while (true) {
    List<CellData[]> batch = reader.readRows(0, offset, 1000);
    if (batch.isEmpty()) break;
    batchProcess(batch); // 批量处理1000行
    offset += 1000;
}
// 顺序分页会复用该 sheet 的读取游标，避免每页重扫；请关闭 reader 释放游标持有的流
```

## 快速开始

### Maven依赖

```xml
<dependency>
    <groupId>cn.itcraft</groupId>
    <artifactId>jxlsb</artifactId>
    <version>1.3.0</version>
</dependency>
```

### 写入示例

```java
import cn.itcraft.jxlsb.api.*;
import java.nio.file.Paths;

// 一次性写入（内存数据）
try (XlsbWriter writer = XlsbWriter.builder().path(Paths.get("output.xlsb")).build()) {
    writer.writeBatch("Sheet1", (row, col) -> CellData.number(row * col), 1000, 10);
}

// 分页追加写入（数据库查询）
try (XlsbWriter writer = XlsbWriter.builder().path(Paths.get("output.xlsb")).build()) {
    writer.startSheet("Orders", 4);
    int offset = 0;
    while (true) {
        List<Order> batch = db.query(offset, 1000);
        if (batch.isEmpty()) break;
        writer.writeRows(batch, offset, (order, col) -> {
            switch (col) {
                case 0: return CellData.number(order.getId());
                case 1: return CellData.text(order.getName());
                case 2: return CellData.number(order.getAmount());
                case 3: return CellData.date(order.getTime());
                default: return CellData.blank();
            }
        });
        offset += batch.size();
    }
    writer.endSheet();
}
```

### 读取示例

```java
import cn.itcraft.jxlsb.api.*;

try (XlsbReader reader = XlsbReader.builder().path(Paths.get("data.xlsb")).build()) {
    // 流式处理
    reader.forEachRow(0, new RowConsumer() {
        void onCell(int row, int col, CellData data) {
            System.out.println(row + "," + col + ": " + data.getValue());
        }
    });
    
    // 分页批量读取
    int offset = 0;
    while (true) {
        List<CellData[]> batch = reader.readRows(0, offset, 1000);
        if (batch.isEmpty()) break;
        // 处理batch
        offset += batch.size();
    }
}
```

### 单元格类型

```java
CellData.text("Hello")       // 文本
CellData.number(3.14159)     // 数字
CellData.date(timestamp)     // 日期（毫秒时间戳）
CellData.bool(true)          // 布尔
CellData.blank()             // 空白

// 数字格式（支持百分比、千分位、负红、货币等）
CellData.percentage(0.1234)           // 0.00%
CellData.numberWithComma(1234567.89)  // #,##0.00
CellData.numberNegativeRed(-1234.56)  // #,##0.00;[Red]-#,##0.00
CellData.currency(1234.56)            // ￥#,##0.00
CellData.time(timestamp)              // h:mm:ss
```

## 功能状态

| 功能 | 状态 | 说明 |
|---|---|---|
| 数字单元格 | ✅ 完整 | 支持整数、浮点数 |
| 文本单元格 | ✅ 完整 | SST优化，大文本支持 |
| 布尔单元格 | ✅ 完整 | |
| 日期单元格 | ✅ 完整 | Excel日期序列号 |
| 空白单元格 | ✅ 完整 | |
| 样式系统 | ✅ 完整 | 字体、边框、填充、对齐 |
| 数字格式 | ✅ 完整 | 自定义格式字符串 |
| 流式写入 | ✅ 完整 | startSheet/writeRows/endSheet |
| 流式读取 | ✅ 完整 | forEachRow回调 |
| 分页读取 | ✅ 完整 | readRows批量返回 |
| 模板填充 | ✅ 完整 | fillBatch/fillAtMarker/startFill |
| 合并单元格 | ✅ 完整 | 模板中合并单元格保留 |
| 公式 | ❌ 不支持 | |
| 图表 | ❌ 不支持 | |
| 条件格式 | ❌ 不支持 | |
| 宏/VBA | ❌ 不支持 | |

## 生产就绪评估

**推荐场景**：
- ✅ 大数据量Excel导出（100K-1M行）
- ✅ 数据库分页查询导出
- ✅ 存储成本敏感（文件小50%）
- ✅ 内存受限环境（堆外内存）
- ✅ 模板报表生成（保留样式、合并单元格）

**不推荐场景**：
- ❌ 需要公式、图表
- ❌ 需要条件格式
- ❌ 需要头尾都有模板的报表（仅支持表头模板）

## 架构

```
┌─────────────────────────────────────────┐
│           API Layer                      │
│  XlsbWriter / XlsbReader                 │
│  writeBatch / writeRows / readRows       │
├─────────────────────────────────────────┤
│       Data Structure Layer               │
│  CellData / RowDataSupplier              │
├─────────────────────────────────────────┤
│       Memory Management Layer            │
│  ByteBufferAllocator (Java 8)            │
│  MemorySegmentAllocator (Java 25+)       │
├─────────────────────────────────────────┤
│       BIFF12 Format Layer                │
│  BrtCellRk / BrtCellReal / BrtCellIsst   │
├─────────────────────────────────────────┤
│           IO Layer                       │
│  ZipContainer / FileChannel              │
└─────────────────────────────────────────┘
```

## 测试覆盖

- **148个测试全部通过**
- 内存层：分配、读写、关闭、泄漏检测
- 格式层：BIFF12记录、VarInt编码
- API层：写入、读取、流式追加
- 性能测试：100K/1M行对比

## 相关文档

- [使用手册](MANUAL.md) — 安装、构建、API 用法与示例
- [变更日志](CHANGELOG.md) — 版本历史

## License

Apache License 2.0
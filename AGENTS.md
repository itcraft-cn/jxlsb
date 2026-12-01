# jxlsb - Java XLSB Library

## 项目描述

纯Java实现的XLSB（Excel Binary Workbook）格式读写库，具有以下特性：

- **零依赖**：仅依赖SLF4J，无需POI等重型库
- **堆外内存**：全量堆外内存架构，追求零GC压力
- **流式API**：支持大规模数据流式写入
- **企业级质量**：支持Java 8+，完善的测试覆盖

## 核心功能

- ✅ XLSB文件写入（数字、文本、布尔、日期、空白）
- ✅ 数字格式（百分比、千分位、负红、货币、日期、时间）
- ✅ Excel/WPS兼容性验证通过
- ✅ 性能优异：比POI快2-3倍，文件小30-50%
- ✅ XLSB文件读取（含顺序分页游标续读）
- ✅ 模板填充（fillBatch/fillAtMarker/startFill）
- ✅ 合并单元格（模板中合并单元格保留）

## 模板填充功能

### API说明

```java
// 基于模板创建Writer
XlsbWriter writer = XlsbWriter.builder()
    .template(Path.of("template.xlsb"))
    .path(Path.of("output.xlsb"))
    .build();

// 固定位置填充
writer.fillBatch(0, dataList, 12, 8);  // sheetIndex, data, startRow, startCol

// 标记查找填充
writer.fillAtMarker("${data}", dataList);  // 查找${data}位置填充

// 流式填充
writer.startFill(0, 12, 8);
writer.fillRows(batch1);
writer.fillRows(batch2);
writer.endFill();
```

### 支持范围

- ✅ 保留模板所有内容：styles.bin、theme、静态文本
- ✅ 保留单元格样式：字体、边框、填充、对齐
- ✅ 保留合并单元格（BrtMergeCell记录）
- ✅ 标记查找填充（如`${data}`）
- ⚠️ **仅支持表头模板**：数据从指定位置向下填充
- ❌ **不支持尾部模板**：填充后无法保留底部静态内容

### 设计限制

当前模板填充设计为"表头模板"模式：
- 模板内容（标题、字段名、合并单元格）在顶部保留
- 填充数据从指定位置开始向下追加
- 填充区域覆盖原有内容（包括标记单元格）
- 填充后不保留底部模板内容

**适用场景**：
- 报表模板（标题+字段名+数据区域）
- 统计表（表头固定，数据动态）
- 名单导出（字段名保留，人员数据填充）

**不适用场景**：
- 头尾都有模板（如签名区在底部）
- 多区域填充（如标题+数据+汇总）

## 性能数据

**100K行 × 10列测试结果：**
- jxlsb: 2.75 MB, 354 ms
- FastExcel: 5.42 MB, 560 ms
- EasyExcel: 4.18 MB, 1039 ms
- POI: 4.15 MB, 1571 ms

## AI guide

### 角色定位

1. 你是资深架构师
    - 在开发前，会对需求进行详尽分析，提供多套方案，以上、中、下三策的形式呈现，以备后续决策参考
    - 在设计时，会充分考虑非功能性需求：安全性、可扩展性、可用性、可观测性、性能等
    - 在设计细节时，充分考虑各种设计模式及各语言特性
2. 你是资深开发者，对 Java 非常了解
    - 对 JDK 标准库与主流第三方库均非常熟悉，了解各 JDK 版本差异
    - 擅长 JVM 调优、反射、多线程、Unsafe、网络通信
    - 对 JVM 内存布局非常清楚
    - 开发上偏好面向对象编程（OOP）与接口抽象

### 工作准则

1. 编码前先读取本文件与语言规范；信息不足时先检索代码库，不臆造接口、配置与依赖。
2. 修改遵循最小范围，不顺手重构，不删除或绕过既有测试。
3. 新增或修改逻辑必须有测试或可复现的验证步骤，并在交付说明中写明验证方式。
4. 禁止用 stdout/stderr 输出调试信息，统一使用日志。
5. 提交遵循约定式提交，仅使用当前 `user.name`，不推送远端。

### 环境信息

通过 skill `/java-env` 获取 JDK、mvnd/mvn 的路径与版本。

### 环境变量

`${AI_SPEC_ROOT}` 定义在 bash/zsh 环境变量中，可被读取：`echo ${AI_SPEC_ROOT}`

### 交互规则

必须遵循 `interaction.rules.md` 中描述的规则。

授权读取：${AI_SPEC_ROOT}/rules/interaction.rules.md

项目补充：

1. 所有交互均使用简体中文
2. 处于 AI Coding Plan 包月模式下，不需要担心 Token，专注于高效而完整地工作
3. 持续使用 skill /memrec 记忆
4. 每次沟通产出文件后，均执行 git 提交
5. git 仅以当前 `user.name` 提交，不推送到远端
6. 编排计划或设计时，如过长(>3000行)，拆分为多份文档
7. 重要内容(plan、design等)，随时记录到 MEMORY.md 和 memrec
8. 版本管理忽略 MEMORY.md，写入 .gitignore，不提交到 Git

### 编码规范

授权读取：${AI_SPEC_ROOT}/lang-spec/spec.java.md 授权读取：${AI_SPEC_ROOT}/lang-spec/review.java.md

### 构建与验证

授权读取：${AI_SPEC_ROOT}/lang-spec/ci.java.md

本机 Java 工具链（SpotBugs、PMD、Arthas、async-profiler、jitwatch、堆转储解析等）的路径与用途见 skill `/java-env`，模板不重复维护机器事实。

### MR-JAR（多 JDK 支持）

需要同时满足「JDK8 基线」与「新 JDK 专属 API」（典型：`sun.misc.Unsafe` → `MemorySegment`）时，用 multi-release jar，而不是抬高基线或维护多套构建产物。这套结构对「低版本基线 + 高版本可选实现」普遍适用，不限于 Unsafe。

#### 目录与产物

| 源码目录 | 内容 | 编译产物 |
|----------|------|----------|
| `src/main/java` | 与 JDK 版本无关的代码 | jar 根目录 |
| `src/main/java{N}` | JDK N 专用实现（本项目 N=25，FFM 后端） | `META-INF/versions/{N}/` |
| `src/test/java{N}` | 版本化实现的基准与集成测试 | 测试输出目录 |

MR-JAR 没有 `versions/8`：JDK8 到 N-1 运行的就是根目录类。因此 JDK8 专用源码必须编进根目录，不能指望放进某个版本子目录。

#### 构建接线

- 版本化源码用独立的 `maven-compiler-plugin` execution：`release={N}`、`compileSourceRoots` 覆盖为版本目录、`outputDirectory` 指向 `META-INF/versions/{N}`，并绑定 `process-classes`（确保基础类已就绪）。
- 该 execution 放进按 JDK 区间激活的 profile（`<jdk>[25,)</jdk>`），低版本 JDK 构建自动跳过。
- `maven-jar-plugin` 写入 `Multi-Release: true`，并校验 `source` jar 未遗漏版本目录源码。
- 依赖版本不得按 profile 切换：同一 jar 的 POM 只能声明一个版本，profile 只影响构建机，发布物无法表达差异。

#### 硬约束

1. 基础类不能引用 JDK9+ API；否则 JDK8 运行期会 `NoSuchMethodError`。以 JDK8 clean 构建与运行验证为准。
2. 版本化类只在**从 jar 加载**时生效。跑 `target/classes` 的单元测试永远测基础版；必须另建验证：直接对成品 jar 起独立 JVM 跑探针（本项目用 `AllocatorFactory` 策略名探针）。
3. 版本化类与基础类必须同名同签名；版本化实现只依赖基础公共 API。
4. 后端选择只保留一个开关，启动日志打印实际后端；访问层与桥接层必须读同一开关。
5. 高版本 JDK 的限制要写进文档与代码注释（如 restricted method 与 `--enable-native-access`）。

#### 验收清单

- JDK8 `clean test` 全绿；高版本 JDK `clean package` 全绿。
- 成品 jar 校验：根目录含基础实现、`versions/{N}` 含版本化实现、manifest 含 `Multi-Release: true`。
- 同一 jar 在基线与高版本 JDK 上运行探针，各自报告预期后端且功能自检通过。
- 构建 POM 中不存在按 profile 切换的 compile 依赖版本。
- `source` jar 可追溯到全部源码（含 `java{N}` 目录）。

### 项目特定规范

#### 构建产物：Multi-Release JAR

产物为单一 MR-JAR（`META-INF/MANIFEST.MF` 含 `Multi-Release: true`）：

- 基础层：`src/main/java`，`release 8`，JDK 8–23 使用（ByteBuffer + Unsafe）
- 覆盖层：`src/main/java25`，`release 25`，编译进 `target/classes/META-INF/versions/25`，
  JDK 25+ 自动加载（Foreign Memory API）
- 不再产出 `jdk8` / `jdk9plus` / `jdk25` classifier jar
- 覆盖层选择靠**同名类替换**（`AllocatorFactory`），不要依赖 `META-INF/versions/N` 下的
  版本化资源：classpath 场景下 `ServiceLoader` 读不到版本化 `META-INF/services`
- 发布构建必须 JDK 25+；JDK 8 构建可用但无覆盖层
- 验证方式：`mvn clean package` 后，用 JDK 8/17/23/25/27 分别执行
  `AllocatorFactory.createDefaultAllocator().getStrategyName()`，应分别得到
  `ByteBuffer-Direct` / `MemorySegment-ForeignAPI`

#### 包结构

```
cn.itcraft.jxlsb
├── api/          - 公共API
├── container/    - ZIP容器管理
├── data/         - 数据结构
├── format/       - BIFF12格式
└── util/         - 工具类
```

#### 测试要求

- 单元测试覆盖率 > 80%
- 性能测试使用 JMH
- 所有测试必须通过才能提交

#### 提交规范

遵循约定式提交：
- `feat`: 新功能
- `fix`: 修复bug
- `perf`: 性能优化
- `docs`: 文档更新
- `test`: 测试相关
- `refactor`: 重构

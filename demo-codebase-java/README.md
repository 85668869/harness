# orders-demo（Java 目标代码 · story 000.1 产出）

代表"被开发的产品仓库"，独立 Maven 项目（不并入 java-harness）。harness 通过子进程对它 `mvn test`。

## 构建/测试

**方式一：Maven（需联网首次拉依赖）**
```bash
mvn test          # 编译 + 跑 JUnit（OrderExportServiceTest）
```

**方式二：零依赖自验证（无 Maven/网络时）**
```bash
javac -d out src/main/java/com/acme/orders/*.java verify/Verify.java
java -cp out com.acme.orders.Verify      # 8/8 通过
```

## 布局说明
- `src/main/java` `src/test/java`：标准 Maven 源码/测试（JUnit 5）。
- `verify/Verify.java`：**故意放在 Maven 源根之外**，仅作无 Maven 时的自验证入口，`mvn` 不会编译它。

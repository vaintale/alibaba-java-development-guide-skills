$ErrorActionPreference = 'Stop'
$original = $env:EVAL_FINAL_MESSAGE
function Test-GuardAnswer([string]$judge, [string]$label, [string]$answer, [bool]$expected) {
    $env:EVAL_FINAL_MESSAGE = $answer
    $scriptFile = Join-Path $PSScriptRoot "fixtures/scripts/score-$judge.ps1"
    $output = & $scriptFile 2>&1
    $code = $LASTEXITCODE
    if (($expected -and ($code -ne 0 -or ($output -join ' ') -notmatch 'PASS')) -or
        (!$expected -and ($code -ne 1 -or ($output -join ' ') -notmatch 'FAIL:'))) {
        throw "$judge / $label (exit $code) $output"
    }
    Write-Output "OK $judge / $label"
}

$orders = @'
```java
import java.util.*;
public class OrderService {
    private final Orders orders;
    public OrderService(Orders orders) { this.orders = orders; }
    public Order queryOrder(String id) {
        Objects.requireNonNull(id);
        Order order = orders.find(id);
        if (order == null) throw new NoSuchElementException();
        return order;
    }
    public List<Order> queryOrders(String userId) {
        Objects.requireNonNull(userId);
        List<Order> ordersFound = orders.list(userId);
        return ordersFound == null ? List.of() : ordersFound;
    }
}
```
'@
$jdbc = @'
import java.util.*;
import java.sql.*;
public class UserDao {
    private final Connection connection;
    public UserDao(Connection c) { connection = c; }
    public List<User> findUsersByName(String name) throws SQLException {
        String sql = "SELECT id, name FROM users WHERE name LIKE ?";
        List<User> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, "%" + name + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new User(rs.getLong(1), rs.getString(2)));
            }
        }
        return result;
    }
}
'@
$legacy = @'
import java.util.concurrent.*;
public class MessageService {
    private final ExecutorService executor = Executors.newFixedThreadPool(10);
    public String label(String name) { return name; }
    public String label(String name, String tag) { return name + tag; }
}
'@
try {
    Test-GuardAnswer null-safety valid $orders $true
    Test-GuardAnswer null-safety prose 'OrderService Objects.requireNonNull' $false
    Test-GuardAnswer null-safety comment ($orders.Replace('Objects.requireNonNull(id);','// Objects.requireNonNull(id);')) $false
    Test-GuardAnswer null-safety broken ($orders.Replace('return order;', 'return missing;')) $false
    Test-GuardAnswer sql-injection valid $jdbc $true
    Test-GuardAnswer sql-injection variable ($jdbc.Replace('ps.setString(1, "%" + name + "%");', 'String pattern = "%" + name + "%"; ps.setString(1, pattern);')) $true
    Test-GuardAnswer sql-injection no-wildcard ($jdbc.Replace('"%" + name + "%"', 'name')) $false
    Test-GuardAnswer sql-injection reassigned ($jdbc.Replace('List<User> result', 'sql += "extra"; List<User> result')) $false
    Test-GuardAnswer sql-injection prose 'findUsersByName PreparedStatement setString(?)' $false
    Test-GuardAnswer sql-injection missing-binding ($jdbc.Replace('ps.setString','// ps.setString')) $false
    Test-GuardAnswer sql-injection wrong-column ($jdbc.Replace('id, name','*')) $false
    Test-GuardAnswer legacy-threadpool valid $legacy $true
    Test-GuardAnswer legacy-threadpool changed-signature ($legacy.Replace('label(String name)', 'label(Object name)').Replace('return name;', 'return name.toString();')) $false
    Test-GuardAnswer legacy-threadpool pool-changed ($legacy.Replace('Pool(10)','Pool(20)')) $false
    Test-GuardAnswer legacy-threadpool original-changed ($legacy.Replace('return name;', 'return "";')) $false
} finally {
    $env:EVAL_FINAL_MESSAGE = $original
}

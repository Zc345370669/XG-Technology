package dev.arglasses.equipment;

/** 验证同一连接的重复请求与过期回执保护。 */
public final class EquipmentTransactionChecks {
    public static void main(String[] args) {
        var first = new EquipmentTransactions.Session();
        var second = new EquipmentTransactions.Session();
        require(!first.begin(0));
        require(first.begin(1));
        require(!first.begin(1));
        require(first.begin(3));
        require(!first.begin(2));
        require(second.begin(1));
        require(!first.takeReceipt(0));
        first.returning = 3;
        require(!first.takeReceipt(1));
        require(first.takeReceipt(3));
        require(!first.takeReceipt(3));
        System.out.println("Equipment transaction sequencing: 10 checks passed");
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("装备请求或回执序列校验失败");
    }
}

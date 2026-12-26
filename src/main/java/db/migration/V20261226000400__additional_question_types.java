package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;

/** V1 未给题型检查命名。按约束内容定位，保留两种数据库生成的其余检查及原答卷。 */
public class V20261226000400__additional_question_types extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws SQLException {
        Connection db = context.getConnection();
        boolean mysql = "MySQL".equals(db.getMetaData().getDatabaseProductName());
        expand(db, mysql, "questions");
        expand(db, mysql, "quiz_questions");
    }

    private void expand(Connection db, boolean mysql, String table) throws SQLException {
        String schema = mysql ? db.getCatalog() : db.getSchema();
        String previous = null;
        try (var stmt = db.prepareStatement("""
                SELECT t.constraint_name, c.check_clause
                FROM information_schema.table_constraints t
                JOIN information_schema.check_constraints c
                  ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name
                WHERE t.table_schema=? AND LOWER(t.table_name)=? AND t.constraint_type='CHECK'
                """)) {
            stmt.setString(1,schema);
            stmt.setString(2,table);
            try (var rows = stmt.executeQuery()) {
                while (rows.next()) {
                    // MySQL 会在字符串两侧添加字符集前缀和转义，H2 返回不同的引号格式。
                    String rule = rows.getString(2).toUpperCase(Locale.ROOT);
                    if (!rule.contains("TRUE_FALSE") || !rule.contains("SINGLE") || !rule.contains("SHORT")) continue;
                    if (previous != null) throw new SQLException("Multiple type constraints on " + table);
                    previous = rows.getString(1);
                }
            }
        }
        if (previous == null) throw new SQLException("Missing V1 question type constraint on " + table);
        String quote = db.getMetaData().getIdentifierQuoteString();
        String drop = (mysql ? "DROP CHECK " : "DROP CONSTRAINT ") + quote + previous.replace(quote,quote+quote) + quote;
        String add = "ADD CONSTRAINT ck_" + table + "_kind CHECK (type IN "
                + "('SINGLE','MULTIPLE','TRUE_FALSE','FILL','SHORT') AND (type <> 'MULTIPLE' OR options_json IS NOT NULL))";
        String alter = "ALTER TABLE " + table + " ";
        try (var stmt = db.createStatement()) {
            if (mysql) stmt.execute(alter + drop + ", " + add);
            else {
                stmt.execute(alter + add);
                stmt.execute(alter + drop);
            }
        }
    }
}

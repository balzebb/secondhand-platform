package cn.campus.secondhand;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;

final class SchemaVersionVerifier {
    record Entry(String version,String type,boolean success) {}

    static void verify(Connection connection,String url,String username,String password) throws SQLException {
        var entries=readEntries(connection);
        int target=entries.size()-(!entries.isEmpty()&&"BASELINE".equals(entries.get(0).type())?1:0);
        verifyEntries(entries,target);
        // Validation only: no baseline, migrate, repair or seed operation is available here.
        Flyway.configure().dataSource(url,username,password).locations("classpath:db/migration")
            .initSql("SET SESSION transaction_read_only=ON").baselineOnMigrate(false).cleanDisabled(true)
            .validateOnMigrate(true).validateMigrationNaming(true).target(Integer.toString(target)).load().validate();
    }

    static void verifyEntries(List<Entry> entries) throws SQLException {
        verifyEntries(entries,3);
    }

    static void verifyEntries(List<Entry> entries,int target) throws SQLException {
        if(target<1||target>6)throw new SQLException("Unsupported migration target");
        int offset=!entries.isEmpty()&&"BASELINE".equals(entries.get(0).type())?1:0;
        if(entries.size()!=target+offset||offset==1&&target<3)throw new SQLException("Incomplete or unsupported migration history");
        if(offset==1)require(entries.get(0),"0","BASELINE");
        require(entries.get(offset),"1","SQL");
        if(target>=2)require(entries.get(offset+1),"2","SQL");
        if(target>=3)require(entries.get(offset+2),"3","JDBC");
        if(target>=4)require(entries.get(offset+3),"4","SQL");
        if(target>=5)require(entries.get(offset+4),"5","SQL");
        if(target>=6)require(entries.get(offset+5),"6","SQL");
    }

    static List<Entry> readEntries(Connection connection) throws SQLException {
        var entries=new ArrayList<Entry>();
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT version,type,success FROM flyway_schema_history ORDER BY installed_rank")){
            while(rows.next())entries.add(new Entry(rows.getString(1),rows.getString(2),rows.getBoolean(3)));
        }
        return entries;
    }

    private static void require(Entry entry,String version,String type) throws SQLException {
        try {
            if(!entry.success()||entry.version()==null||!type.equals(entry.type())
                ||!MigrationVersion.fromVersion(entry.version()).equals(MigrationVersion.fromVersion(version)))
                throw new SQLException("Unsuccessful, incomplete or unsupported migration history; do not repair it through backup tools");
        }catch(IllegalArgumentException invalid){throw new SQLException("Unsupported migration version",invalid);}
    }
}

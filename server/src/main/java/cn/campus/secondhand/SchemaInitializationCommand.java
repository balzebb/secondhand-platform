package cn.campus.secondhand;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Set;
import org.flywaydb.core.Flyway;

final class SchemaInitializationCommand {
    static void requireRequest(String[] args,String username) {
        if(args.length!=2||!Set.of("--initialize-schema","--initialize-schema-v4","--initialize-schema-v5","--upgrade-isolated-schema-v5").contains(args[0]))throw new IllegalArgumentException("Unsupported schema operation or arity");
        if(!args[1].matches("campus_secondhand(?:_schema_[0-9a-f]{12})?"))throw new IllegalArgumentException("Refuse unrelated or fixed test database");
        if("--upgrade-isolated-schema-v5".equals(args[0])&&!args[1].matches("campus_secondhand_schema_[0-9a-f]{12}"))throw new IllegalArgumentException("V5 upgrade requires an isolated random schema; normal publication is not enabled");
        if(!"root".equals(username))throw new IllegalArgumentException("Initialization requires the local maintenance root account");
    }
    static int target(String[] args) {
        requireRequest(args,"root");
        return Set.of("--initialize-schema-v5","--upgrade-isolated-schema-v5").contains(args[0])?5:"--initialize-schema-v4".equals(args[0])?4:3;
    }

    static void requireEmpty(long objectCount) throws SQLException {
        if(objectCount!=0)throw new SQLException("Initialization requires a completely empty database; use verified explicit adoption for existing data");
    }

    static void run(String[] args) throws Exception {
        String username=System.getenv().getOrDefault("SECONDHAND_DB_USER","secondhand_app");
        requireRequest(args,username);
        int target=target(args);
        String password=java.util.Objects.requireNonNull(System.getenv("SECONDHAND_DB_PASSWORD"),"SECONDHAND_DB_PASSWORD is required"),schema=args[1];
        var scope=DatabaseInstanceScope.current();String url=scope.jdbcUrl(schema);
        try(var connection=DriverManager.getConnection(url,username,password)){
            scope.verify(connection);
            if(!scalar(connection,"SELECT @@offline_mode").equals("0"))throw new SQLException("Refuse an active maintenance/recovery window");
            String lease="campus-secondhand-maintenance-v1";
            if(!scalar(connection,"SELECT GET_LOCK('"+lease+"',0)").equals("1"))throw new SQLException("Another initialization command owns the lease");
            try{
                if(!scalar(connection,"SELECT @@offline_mode").equals("0"))throw new SQLException("Refuse an active maintenance/recovery window");
                if("--upgrade-isolated-schema-v5".equals(args[0])){
                    SchemaVersionVerifier.verifyEntries(SchemaVersionVerifier.readEntries(connection),4);
                    SchemaVersionVerifier.verify(connection,url,username,password);
                    new SchemaAdoptionVerifier().verifyMigrated(connection,SchemaAdoptionVerifier.Profile.CURRENT,4);
                }else requireEmpty(Long.parseLong(scalar(connection,"SELECT (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE())+(SELECT COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA=DATABASE())+(SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA=DATABASE())")));
                var flyway=Flyway.configure().dataSource(url,username,password).locations("classpath:db/migration")
                    .baselineOnMigrate(false).cleanDisabled(true).validateOnMigrate(true).validateMigrationNaming(true).target(Integer.toString(target)).load();
                flyway.migrate();
                SchemaVersionVerifier.verify(connection,url,username,password);
                SchemaVersionVerifier.verifyEntries(SchemaVersionVerifier.readEntries(connection),target);
                new SchemaAdoptionVerifier().verifyMigrated(connection,SchemaAdoptionVerifier.Profile.CURRENT,target);
                System.out.println("PASS fresh schema initialized: V001-V00"+target+" validated; no baseline, business beans or seeds started");
            }finally{scalar(connection,"SELECT RELEASE_LOCK('"+lease+"')");}
        }
    }

    private static String scalar(Connection connection,String query) throws SQLException {
        try(var statement=connection.createStatement();var rows=statement.executeQuery(query)){
            if(!rows.next())throw new SQLException("Initialization control query returned no row");
            return rows.getString(1);
        }
    }
}

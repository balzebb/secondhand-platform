package cn.campus.secondhand;

import java.sql.DriverManager;
import java.util.Locale;

final class SchemaVerificationCommand {
    static void run(String[] args) throws Exception {
        if(args.length!=3)throw new IllegalArgumentException("Usage: --verify-schema CURRENT|LEGACY|CURRENT_VERSIONED|LEGACY_VERSIONED database");
        String requested=args[1].toUpperCase(Locale.ROOT);
        boolean versioned=requested.endsWith("_VERSIONED");
        var profile=SchemaAdoptionVerifier.Profile.valueOf(versioned?requested.substring(0,requested.length()-10):requested);
        String schema=args[2];
        if(!schema.matches("campus_secondhand(?:_native_test|_schema_[0-9a-f]{12})?"))throw new IllegalArgumentException("Refuse unrelated database name");
        String username=System.getenv().getOrDefault("SECONDHAND_DB_USER","secondhand_app"),password=java.util.Objects.requireNonNull(System.getenv("SECONDHAND_DB_PASSWORD"),"SECONDHAND_DB_PASSWORD is required");
        var scope=DatabaseInstanceScope.current();String url=scope.jdbcUrl(schema);
        try(var connection=DriverManager.getConnection(url,username,password)){
            scope.verify(connection);
            connection.setReadOnly(true);
            if(versioned){
                SchemaVersionVerifier.verify(connection,url,username,password);
                var entries=SchemaVersionVerifier.readEntries(connection);
                int target=entries.size()-(!entries.isEmpty()&&"BASELINE".equals(entries.get(0).type())?1:0);
                new SchemaAdoptionVerifier().verifyMigrated(connection,profile,target);
            }else new SchemaAdoptionVerifier().verify(connection,profile);
            System.out.println("PASS read-only schema profile "+requested+"; no migration history, business data or seeds modified");
        }
    }
}

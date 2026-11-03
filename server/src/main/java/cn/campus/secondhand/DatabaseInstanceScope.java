package cn.campus.secondhand;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.regex.Pattern;

final class DatabaseInstanceScope {
    private static final String PROJECT="E:/软件工程开发/secondhand-platform";
    private static final String FIXTURE_KEY="SECONDHAND_INSTANCE_FIXTURE";
    private static final String DATA_DIRECTORY_KEY="SECONDHAND_INSTANCE_DATA_DIRECTORY";
    private final int port;
    private final String dataDirectory;
    private DatabaseInstanceScope(int port,String dataDirectory){this.port=port;this.dataDirectory=dataDirectory;}
    static DatabaseInstanceScope current(){return fromEnvironment(System.getenv());}
    static DatabaseInstanceScope fromEnvironment(Map<String,String> environment){
        if(!environment.containsKey(FIXTURE_KEY)){
            String override=environment.get(DATA_DIRECTORY_KEY);
            String dataDirectory=override==null||override.isBlank()?PROJECT+"/data/mysql-windows":normalizeDirectory(override);
            return new DatabaseInstanceScope(3307,dataDirectory);
        }
        String id=environment.get(FIXTURE_KEY);
        if(id==null||!id.matches("[0-9a-f]{12}"))throw new IllegalArgumentException("Invalid explicit installation fixture identity");
        return new DatabaseInstanceScope(3308,PROJECT+"/data/native-install-"+id+"/mysql");
    }
    int port(){return port;}
    String dataDirectory(){return dataDirectory;}
    String jdbcUrl(String schema){
        requireSchema(schema);
        return "jdbc:mysql://127.0.0.1:"+port+"/"+schema+"?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai";
    }
    void requireUrl(String url){
        if(url==null||!Pattern.matches("jdbc:mysql://127\\.0\\.0\\.1:"+port+"/campus_secondhand(?:_native_test|_schema_[0-9a-f]{12})?(?:\\?[^\\r\\n]*)?",url))throw new IllegalArgumentException("Refuse datasource outside explicit local instance scope");
    }
    void verify(Connection connection) throws SQLException {
        requireSchema(connection.getCatalog());requireUrl(connection.getMetaData().getURL());
        try(var statement=connection.createStatement();var rows=statement.executeQuery("SELECT @@port,@@datadir")){
            if(!rows.next()||rows.getInt(1)!=port||!normalizeDirectory(rows.getString(2)).equals(dataDirectory))throw new SQLException("Refuse unrelated MySQL instance identity");
        }
    }
    static String normalizeDirectory(String value){return value==null?"":value.replace('\\','/').replaceAll("/+$","");}
    private static void requireSchema(String schema){if(schema==null||!schema.matches("campus_secondhand(?:_native_test|_schema_[0-9a-f]{12})?"))throw new IllegalArgumentException("Refuse unrelated database name");}
}

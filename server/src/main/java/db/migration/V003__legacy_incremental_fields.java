package db.migration;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.zip.CRC32;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V003__legacy_incremental_fields extends BaseJavaMigration {
    private record Column(String table,String name,String type,boolean nullable,String definition) {}
    private record Index(String table,String name,List<String> columns) {}
    private static final List<Column> COLUMNS=List.of(
        new Column("sh_admin","role","varchar(24)",false,"VARCHAR(24) NOT NULL DEFAULT 'ADMIN'"),
        new Column("sh_admin","status","int",false,"INT NOT NULL DEFAULT 0"),
        new Column("sh_report","source","varchar(24)",false,"VARCHAR(24) NOT NULL DEFAULT 'MEMBER_REPORT'"),
        new Column("sh_report","source_actor_id","bigint",true,"BIGINT NULL"),
        new Column("sh_report","request_key","varchar(100)",true,"VARCHAR(100) NULL"),
        new Column("sh_product_image","deleted","bit(1)",false,"BIT NOT NULL DEFAULT b'0'"),
        new Column("sh_ticket_chat_message","request_id","varchar(64)",true,"VARCHAR(64) NULL")
    );
    private static final List<Index> INDEXES=List.of(
        new Index("sh_report","request_key",List.of("request_key")),
        new Index("sh_ticket_chat_message","uq_ticket_message_request",List.of("ticket_id","sender_type","sender_id","request_id"))
    );
    @Override public Integer getChecksum(){
        try(var stream=getClass().getResourceAsStream("V003__legacy_incremental_fields.class")){
            if(stream==null)throw new IllegalStateException("Migration bytecode missing");
            var crc=new CRC32();crc.update(stream.readAllBytes());return (int)crc.getValue();
        }catch(IOException error){throw new IllegalStateException("Cannot checksum migration",error);}
    }
    @Override public boolean canExecuteInTransaction(){return false;}
    @Override public void migrate(Context context) throws SQLException {
        Connection connection=context.getConnection();
        for(Column column:COLUMNS)validateColumn(connection,column);
        for(Index index:INDEXES)validateIndex(connection,index);
        boolean legacyRole=!hasColumn(connection,"sh_admin","role");
        for(Column column:COLUMNS)if(!hasColumn(connection,column.table,column.name))execute(connection,"ALTER TABLE "+column.table+" ADD COLUMN "+column.name+" "+column.definition);
        for(Index index:INDEXES)if(!hasIndex(connection,index))execute(connection,"ALTER TABLE "+index.table+" ADD UNIQUE KEY "+index.name+" ("+String.join(",",index.columns)+")");
        if(legacyRole)execute(connection,"UPDATE sh_admin SET role='SUPER_ADMIN' WHERE username='admin'");
        execute(connection,"UPDATE sh_support_ticket SET status='WAITING' WHERE status='OPEN'");
    }
    private static boolean hasColumn(Connection connection,String table,String name) throws SQLException {
        try(var query=connection.prepareStatement("SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND COLUMN_NAME=?")){
            query.setString(1,table);query.setString(2,name);try(var rows=query.executeQuery()){return rows.next();}
        }
    }
    private static void validateColumn(Connection connection,Column column) throws SQLException {
        try(var query=connection.prepareStatement("SELECT COLUMN_TYPE,IS_NULLABLE FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND COLUMN_NAME=?")){
            query.setString(1,column.table);query.setString(2,column.name);
            try(var rows=query.executeQuery()){
                if(rows.next()&&(!column.type.equalsIgnoreCase(rows.getString(1))||column.nullable!="YES".equals(rows.getString(2))))throw new SQLException("Unsupported legacy column: "+column.table+"."+column.name);
            }
        }
    }
    private static boolean hasIndex(Connection connection,Index index) throws SQLException {
        try(var query=connection.prepareStatement("SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND INDEX_NAME=?")){
            query.setString(1,index.table);query.setString(2,index.name);try(var rows=query.executeQuery()){return rows.next();}
        }
    }
    private static void validateIndex(Connection connection,Index index) throws SQLException {
        try(var query=connection.prepareStatement("SELECT COLUMN_NAME,NON_UNIQUE,SUB_PART FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND INDEX_NAME=? ORDER BY SEQ_IN_INDEX")){
            query.setString(1,index.table);query.setString(2,index.name);
            try(var rows=query.executeQuery()){
                int position=0;
                while(rows.next()){
                    if(position>=index.columns.size()||!index.columns.get(position++).equals(rows.getString(1))||rows.getInt(2)!=0||rows.getObject(3)!=null)throw new SQLException("Unsupported legacy index: "+index.table+"."+index.name);
                }
                if(position!=0&&position!=index.columns.size())throw new SQLException("Incomplete legacy index: "+index.table+"."+index.name);
            }
        }
    }
    private static void execute(Connection connection,String sql) throws SQLException {try(var statement=connection.createStatement()){statement.execute(sql);}}
}

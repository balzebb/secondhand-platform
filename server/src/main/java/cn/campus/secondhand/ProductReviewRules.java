package cn.campus.secondhand;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.*;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

@Service
public class ProductReviewRules {
    public record Hit(long reportId,String summary) {}
    private final JdbcTemplate db;
    private final List<String> keywords;
    public ProductReviewRules(JdbcTemplate db,Environment environment){
        this.db=db;
        keywords=canonicalKeywords(Binder.get(environment).bind("market.product-review-keywords",Bindable.listOf(String.class)).orElse(List.of()));
    }
    static String normalize(String value){return Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);}
    static List<String> canonicalKeywords(List<String> input){
        if(input.size()>50)throw new IllegalArgumentException("商品复核关键词最多 50 项");
        SortedSet<String> values=new TreeSet<>();
        for(String term:input){
            if(term==null)throw new IllegalArgumentException("商品复核关键词不能为空");
            String normalized=normalize(term.trim());
            if(normalized.isBlank()||normalized.length()>64)throw new IllegalArgumentException("商品复核关键词须为 1 至 64 字符");
            if(!values.add(normalized))throw new IllegalArgumentException("商品复核关键词规范化后不能重复");
        }
        return List.copyOf(values);
    }
    static List<String> matches(List<String> keywords,Map<String,Object> product){
        List<String> fields=List.of("title","category","description").stream().map(field->normalize(Objects.toString(product.get(field),""))).toList();
        return keywords.stream().filter(keyword->fields.stream().anyMatch(field->field.contains(keyword))).toList();
    }
    static String caseKey(long productId,List<String> keywords,Map<String,Object> product){
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            List<String> values=new ArrayList<>(keywords);
            for(String field:List.of("title","category","description"))values.add(normalize(Objects.toString(product.get(field),"")));
            for(String value:values){byte[] bytes=value.getBytes(StandardCharsets.UTF_8);digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);}
            return "RULE:"+productId+":"+HexFormat.of().formatHex(digest.digest());
        }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    public Hit scan(long productId){
        if(keywords.isEmpty())return null;
        Map<String,Object> product=db.queryForMap("SELECT title,category,description FROM sh_product WHERE id=? AND deleted=0",productId);
        List<String> hits=matches(keywords,product);
        if(hits.isEmpty())return null;
        String terms=String.join("、",hits);
        int end=Math.min(450,terms.length());if(end>0&&Character.isHighSurrogate(terms.charAt(end-1)))end--;
        String summary="规则提示需人工复核："+terms.substring(0,end);
        String key=caseKey(productId,keywords,product);
        GeneratedKeyHolder generated=new GeneratedKeyHolder();
        try{
            db.update(connection->{var statement=connection.prepareStatement("INSERT INTO sh_report(target_type,target_id,reporter_id,reason,status,source,source_actor_id,request_key) VALUES ('PRODUCT',?,0,?,'SUBMITTED','RULE_HIT',0,?)",java.sql.Statement.RETURN_GENERATED_KEYS);statement.setLong(1,productId);statement.setString(2,summary);statement.setString(3,key);return statement;},generated);
        }catch(DuplicateKeyException duplicate){
            if(db.queryForList("SELECT id FROM sh_report WHERE request_key=? AND source='RULE_HIT' AND target_type='PRODUCT' AND target_id=? AND deleted=0 FOR UPDATE",key,productId).isEmpty())throw duplicate;
            return null;
        }
        return new Hit(Objects.requireNonNull(generated.getKey()).longValue(),summary);
    }
}

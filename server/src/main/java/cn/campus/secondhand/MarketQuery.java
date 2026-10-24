package cn.campus.secondhand;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

record MarketQuery(String where,List<Object> arguments,String order) {
    static MarketQuery build(int page,int size,String keyword,String category,BigDecimal minimum,BigDecimal maximum,int condition,String sort) {
        ApiController.validatePublicationPage(page,size,null);
        if(keyword!=null&&keyword.length()>160||category!=null&&category.length()>32||!Set.of(0,7,8,9).contains(condition)||!Set.of("default","price-asc","price-desc").contains(sort))throw invalid();
        validatePrice(minimum);validatePrice(maximum);
        if(minimum!=null&&maximum!=null&&minimum.compareTo(maximum)>0)throw invalid();
        StringBuilder where=new StringBuilder(" WHERE p.deleted=0 AND p.status='ON_SALE'");
        List<Object> arguments=new ArrayList<>();
        if(keyword!=null&&!keyword.isBlank()){where.append(" AND LOCATE(?,p.title)>0");arguments.add(keyword.strip());}
        if(category!=null&&!category.isBlank()){where.append(" AND p.category=?");arguments.add(category.strip());}
        if(minimum!=null){where.append(" AND p.price>=?");arguments.add(minimum);}
        if(maximum!=null){where.append(" AND p.price<=?");arguments.add(maximum);}
        if(condition>0){where.append(" AND p.condition_level>=?");arguments.add(condition);}
        String order=switch(sort){case "price-asc"->"p.price ASC,p.id DESC";case "price-desc"->"p.price DESC,p.id DESC";default->"p.id DESC";};
        return new MarketQuery(where.toString(),List.copyOf(arguments),order);
    }
    private static void validatePrice(BigDecimal price){if(price!=null&&(price.signum()<0||price.compareTo(new BigDecimal("99999999.99"))>0||price.stripTrailingZeros().scale()>2))throw invalid();}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"市场筛选参数无效");}
}

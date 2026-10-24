package cn.campus.secondhand;

import java.math.BigDecimal;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class TradeCompletionPolicy {
    static int rating(BigDecimal value){
        try{int rating=value.intValueExact();if(rating>=1&&rating<=5)return rating;}
        catch(ArithmeticException|NullPointerException ignored){}
        throw bad("评分须为1至5的整数");
    }
    static String content(String value){
        String text=value==null?"":value.trim();
        if(text.length()>500)throw bad("评价内容不能超过500字");
        return text;
    }
    static long counterparty(long author,Map<String,Object> order){
        long buyer=((Number)order.get("buyer_id")).longValue(),seller=((Number)order.get("seller_id")).longValue();
        if(author==buyer)return seller;
        if(author==seller)return buyer;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,"仅交易双方可评价");
    }
    static void requireCompleted(Map<String,Object> order){if(!"COMPLETED".equals(order.get("status")))throw bad("仅已完成订单可以评价");}
    static void requireConfirmed(Map<String,Object> confirmation){
        if(((Number)confirmation.get("required")).intValue()!=0&&confirmation.get("confirmed_at")==null)throw bad("请先确认接单，再发货");
    }
    private static ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
}

package dev.snip;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;

class SniplineTest {
    private static final String KEY = "a".repeat(32);
    private static final String LINK = "https://example.com/path?x=1";
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST","/api/links");
    private long hits;
    private final Snipline app = new Snipline(new JdbcTemplate(){
        @Override public <T>T queryForObject(String sql, Class<T> type,Object... args){
            return type.cast(++hits);
        }
        @Override public int update(String sql, Object... args){return 1;}
        @Override public List<Map<String,Object>> queryForList(String sql,Object... args){
            if("taken".equals(args[0]))return List.of();
            return List.of(Map.of("slug",args[0]));
        }
    });
    private int create(String alias,int ttl){
        return app.links(KEY,new Snipline.Input(LINK,alias,ttl),request).getStatusCode().value();
    }
    @Test void acceptsHttps(){assertTrue(Snipline.valid(LINK,"localhost"));}
    @Test void rejectsInvalidTargets(){
        for(String bad:List.of("http://host.com","javascript:alert(1)","https://127.0.0.1","https://me@example.com","https://example.com:9000","https://demo.site","https://foo.internal"))
            assertFalse(Snipline.valid(bad,"demo.site"),bad);
    }
    @Test void requiresWorkspace(){assertEquals(401,app.links("",null,request).getStatusCode().value());}
    @Test void createsAlias(){assertEquals(201,create("my-link",3600));}
    @Test void createsRandomAlias(){assertEquals(201,create("",86400));}
    @Test void rejectsDuplicate(){assertEquals(409,create("taken",3600));}
    @Test void rejectsBadExpiry(){assertEquals(400,create("test",0));}
    @Test void rejectsReservedAlias(){assertEquals(400,create("api",604800));}
    @Test void limitsCreates(){hits=10;assertEquals(429,create("new",3600));}
}

package dev.snip;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.annotation.PreDestroy;

@SpringBootApplication
@RestController
public class Snipline {
    public static void main(String[] args) {
        String url = System.getenv("DATABASE_URL");
        if (url != null && !url.isBlank()) {
            URI dbUri = URI.create(url);
            String[] auth = dbUri.getUserInfo().split(":", 2);
            String port = dbUri.getPort() < 0 ? "" : ":" + dbUri.getPort();
            String query = dbUri.getRawQuery() == null ? "" : "?" + dbUri.getRawQuery();
            System.setProperty("spring.datasource.url", "jdbc:postgresql://" + dbUri.getHost()
                    + port + dbUri.getRawPath() + query);
            System.setProperty("spring.datasource.username", auth[0]);
            System.setProperty("spring.datasource.password", auth[1]);
        }
        SpringApplication.run(Snipline.class,args);
    }
    private final JdbcTemplate db;
    private final ThreadPoolExecutor analytics = new ThreadPoolExecutor(2,4,20,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(512),new ThreadPoolExecutor.CallerRunsPolicy());
    public Snipline(JdbcTemplate db){this.db=db;}
    @PreDestroy void close(){analytics.shutdown();}
    public record Input(String url,String alias,int ttl){}
    static String hash(String s){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    static boolean valid(String url,String host){
        try{
            if(url==null||url.length()>2048)return false;
            URI u=URI.create(url);
            String h=u.getHost();
            return "https".equalsIgnoreCase(u.getScheme()) && u.getUserInfo()==null && u.getPort()==-1
              && h!=null && !h.equalsIgnoreCase(host) && h.matches("(?i)([a-z0-9-]+\\.)+[a-z]{2,63}")
              && !h.matches("(?i).*\\.(local|internal|localhost|lan|test|invalid|home)");
        } catch(IllegalArgumentException e){return false;}
    }
    boolean limited(HttpServletRequest req,String bucket,int limit){
        long minute=System.currentTimeMillis()/60000;
        String id=hash(req.getRemoteAddr()+":"+bucket+":"+minute);
        Long n=db.queryForObject("INSERT INTO limits VALUES (?,?,1) ON CONFLICT(identity) DO UPDATE SET hits=limits.hits+1 RETURNING hits",Long.class,id,minute);
        if(n==1)db.update("DELETE FROM limits WHERE minute < ?",minute-2);
        return n>limit;
    }
    static ResponseEntity<?> error(int status,String msg){return ResponseEntity.status(status).body(Map.of("error",msg));}
    @RequestMapping(value="/api/links",method={RequestMethod.GET,RequestMethod.POST})
    public ResponseEntity<?> links(@RequestHeader(value="X-Workspace",defaultValue="") String key,
            @RequestBody(required=false) Input b,HttpServletRequest req){
        if(!key.matches("[a-f0-9]{32}"))return error(401,"Missing workspace key");
        boolean read=req.getMethod().equals("GET");
        if(limited(req,req.getMethod(),read?50:10))return error(429,"Try again next minute.");
        String owner=hash(key);
        String fields="slug,url,created,expires,clicks,lastclick";
        if(read)return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
            db.queryForList("SELECT "+fields+" FROM links WHERE owner=? ORDER BY created DESC LIMIT 100",owner));
        if(b==null||!valid(b.url(),req.getServerName()))return error(400,"Enter a public HTTPS URL.");
        if(!Set.of(3600,86400,604800,2592000).contains(b.ttl()))return error(400,"Choose an expiry.");
        String slug=b.alias()==null||b.alias().isEmpty()?UUID.randomUUID().toString().substring(0,8):b.alias();
        if(!slug.matches("[A-Za-z0-9_-]{3,40}")||slug.equalsIgnoreCase("api")||slug.equals("error"))return error(400,"Invalid or reserved alias.");
        long now=System.currentTimeMillis();
        var rows=db.queryForList("INSERT INTO links(slug,url,owner,created,expires) VALUES(?,?,?,?,?) ON CONFLICT(slug) DO NOTHING RETURNING "+fields,
                slug,URI.create(b.url()).toASCIIString(),owner,now,now+b.ttl()*1000L);
        return rows.isEmpty()?error(409,"Alias taken. Try another."):ResponseEntity.status(201).body(rows.get(0));
    }
    @GetMapping("/{slug:[a-zA-Z0-9_-]+}")
    public ResponseEntity<?> redirect(@PathVariable("slug") String slug,HttpServletRequest req){
        if(slug.length()>40||slug.length()<3)return error(404,"Unknown link");
        if(limited(req,"visit",120))return error(429,"Try again next minute.");
        long now=System.currentTimeMillis();
        String url=Redis.command("GET","link:"+slug);
        if(url==null){
            var rows=db.queryForList("SELECT url,expires FROM links WHERE slug=?",slug);
            if(rows.isEmpty())return error(404,"Unknown link");
            long expiry=((Number)rows.get(0).get("expires")).longValue();
            if(expiry<=System.currentTimeMillis())return error(410,"Link expired");
            url=(String)rows.get(0).get("url");
            Redis.command("SET","link:"+slug,url,"PXAT",Long.toString(expiry));
        }
        if(req.getMethod().equals("GET"))analytics.execute(()->db.update(
            "UPDATE links SET clicks=clicks+1,lastclick=GREATEST(lastclick,?) WHERE slug=?",now,slug));
        return ResponseEntity.status(302).cacheControl(CacheControl.noStore()).header("Referrer-Policy","no-referrer").location(URI.create(url)).build();
    }
}

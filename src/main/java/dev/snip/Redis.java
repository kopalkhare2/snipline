package dev.snip;

import java.io.*;
import java.net.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Minimal RESP2 transport for GET and SET on the internal Compose network.
 * Cache misses and transient Redis failures both fall back to PostgreSQL. */
final class Redis {
    static String command(String... args) {
        try(Socket socket=new Socket()){
            socket.connect(new InetSocketAddress(System.getenv().getOrDefault("REDIS_HOST","127.0.0.1"),6379),350);
            socket.setSoTimeout(350);
            var out=new BufferedOutputStream(socket.getOutputStream());
            out.write(("*"+args.length+"\r\n").getBytes(UTF_8));
            for(String arg:args){
                byte[] bytes=arg.getBytes(UTF_8);
                out.write(("$"+bytes.length+"\r\n").getBytes(UTF_8));
                out.write(bytes);
                out.write("\r\n".getBytes(UTF_8));
            }
            out.flush();
            var in=new BufferedInputStream(socket.getInputStream());
            StringBuilder line=new StringBuilder();
            int c;
            while((c=in.read())!=-1&&c!='\n'&&line.length()<128)if(c!='\r')line.append((char)c);
            if(line.toString().equals("+OK"))return "OK";
            if(!line.toString().startsWith("$"))return null;
            int length=Integer.parseInt(line.substring(1));
            if(length<0||length>32768)return null;
            byte[] data=in.readNBytes(length);
            return data.length==length?new String(data,UTF_8):null;
        }catch(IOException|NumberFormatException ex){return null;}
    }
}

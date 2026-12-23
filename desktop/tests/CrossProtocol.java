package com.vyperia.phonecloner;
import java.io.*;
import java.nio.file.*;
import java.net.*;
import java.util.*;
public class CrossProtocol {
 static Transfer.Progress progress=new Transfer.Progress(){public void begin(long n,int count){} public void file(String n,int c){} public void bytes(long n){}};
 public static void main(String[] args) throws Exception {
   if(args[0].equals("recv")) {
     File root=new File(args[1]), receipts=new File(args[2]);root.mkdirs();receipts.mkdirs();byte[] key=Wire.random(32);
     try(var server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) {
       Files.writeString(Path.of(args[3]),"vpc1://127.0.0.1:"+server.getLocalPort()+"/"+Base64.getUrlEncoder().withoutPadding().encodeToString(key));
       server.setSoTimeout(20000);
       try(var socket=server.accept();var wire=Wire.connect(socket.getInputStream(),socket.getOutputStream(),key,false)) {
         socket.setSoTimeout(60000);
         int n=Transfer.receive(wire,(name,rows)->Set.of("file"),progress,(id,rows)->new TransferStore(root,receipts,id,rows));
         System.out.println("JAVA RECEIVED "+n);
       }
     }
   } else {
     URI uri=URI.create(Files.readString(Path.of(args[1])));byte[] key=Base64.getUrlDecoder().decode(uri.getPath().substring(1));File f=new File(args[2]);
     var source=new Source(f.getPath(),"Files/"+f.getName(),"file","file",f.length(),f.lastModified());
     try(var socket=new Socket(uri.getHost(),uri.getPort());var wire=Wire.connect(socket.getInputStream(),socket.getOutputStream(),key,true)) {
       socket.setSoTimeout(60000);
       int n=Transfer.send(null,wire,List.of(source),UUID.randomUUID().toString(),"Java Android source",progress);
       System.out.println("JAVA SENT "+n);
     }
   }
 }
}

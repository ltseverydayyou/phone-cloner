import java.io.*;
import javax.imageio.ImageIO;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.*;
class QrDecode { public static void main(String[] args) throws Exception { var img=ImageIO.read(new File(args[0])); int w=img.getWidth(),h=img.getHeight(); var s=new RGBLuminanceSource(w,h,img.getRGB(0,0,w,h,null,0,w)); String decoded=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(s))).getText(); if(!decoded.equals("vpc1://192.168.123.123:65535/ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopq")) throw new IllegalStateException("mismatch"); System.out.println("ZXing 3.5.4 decoded exact QR pairing URI"); } }

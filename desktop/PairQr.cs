using System.Drawing;
using System.Drawing.Drawing2D;
using System.Text;
namespace Vyperia.PhoneCloner;

// Small local encoder for VPC1 ASCII pairing URIs: QR Model 2, version 4,
// error correction L, byte mode. No online QR generation or disclosure of keys.
// ISO/IEC 18004: 80 data codewords + one block of 20 RS check codewords.
internal static class PairQr
{
    const int N=33;
    internal static Bitmap Image(string text)
    {
        byte[] bytes=Encoding.ASCII.GetBytes(text);
        if(bytes.Length>78||text.Any(c=>c>127))throw new ArgumentException("Pairing code exceeds QR capacity.");
        var bits=new List<bool>(640);
        void Append(int n,int width){for(int i=width-1;i>=0;i--)bits.Add(((n>>i)&1)!=0);}
        Append(4,4);Append(bytes.Length,8);foreach(byte b in bytes)Append(b,8);
        Append(0,Math.Min(4,640-bits.Count));
        while(bits.Count%8!=0)bits.Add(false);
        var data=new List<byte>();for(int i=0;i<bits.Count;i+=8){int n=0;for(int j=0;j<8;j++)n=n*2+(bits[i+j]?1:0);data.Add((byte)n);}
        for(int i=0;data.Count<80;i++)data.Add((byte)(i%2==0?0xec:0x11));
        var divisor=new byte[20];divisor[^1]=1;byte root=1;
        for(int i=0;i<20;i++){for(int j=0;j<20;j++){divisor[j]=Multiply(divisor[j],root);if(j+1<20)divisor[j]^=divisor[j+1];}root=Multiply(root,2);}
        var remainder=new byte[20];
        foreach(byte b in data){byte factor=(byte)(b^remainder[0]);Array.Copy(remainder,1,remainder,0,19);remainder[^1]=0;for(int j=0;j<20;j++)remainder[j]^=Multiply(divisor[j],factor);}
        data.AddRange(remainder);
        var m=new bool[N,N];var reserved=new bool[N,N];
        void Set(int x,int y,bool dark){if(x<0||y<0||x>=N||y>=N)return;m[x,y]=dark;reserved[x,y]=true;}
        void Finder(int cx,int cy){for(int dy=-4;dy<=4;dy++)for(int dx=-4;dx<=4;dx++){int dist=Math.Max(Math.Abs(dx),Math.Abs(dy));Set(cx+dx,cy+dy,dist!=2&&dist!=4);}}
        for(int i=0;i<N;i++){Set(6,i,i%2==0);Set(i,6,i%2==0);}
        Finder(3,3);Finder(N-4,3);Finder(3,N-4);
        for(int y=-2;y<=2;y++)for(int x=-2;x<=2;x++)Set(26+x,26+y,Math.Max(Math.Abs(x),Math.Abs(y))!=1);
        // Format data: level L (01), mask 0 (000), BCH(15,5) XOR 0x5412.
        int formatData=8, rem=formatData;
        for(int i=0;i<10;i++)rem=(rem<<1)^((rem>>9)*0x537);
        int format=((formatData<<10)|rem)^0x5412;
        bool Bit(int i)=>((format>>i)&1)!=0;
        for(int i=0;i<=5;i++)Set(8,i,Bit(i));Set(8,7,Bit(6));Set(8,8,Bit(7));Set(7,8,Bit(8));
        for(int i=9;i<15;i++)Set(14-i,8,Bit(i));
        for(int i=0;i<8;i++)Set(N-1-i,8,Bit(i));
        for(int i=8;i<15;i++)Set(8,N-15+i,Bit(i));
        Set(8,N-8,true);
        int k=0;
        for(int right=N-1;right>=1;right-=2){
            if(right==6)right=5;
            bool up=((right+1)&2)==0;
            for(int v=0;v<N;v++){int y=up?N-1-v:v;for(int j=0;j<2;j++){int x=right-j;if(reserved[x,y])continue;bool b=k<data.Count*8&&((data[k>>3]>>(7-(k&7)))&1)!=0;m[x,y]=b^((x+y)%2==0);k++;}}
        }
        if(k!=807)throw new InvalidOperationException("QR module count mismatch.");
        const int scale=6,pad=4;
        var bitmap=new Bitmap((N+2*pad)*scale,(N+2*pad)*scale);
        using var g=Graphics.FromImage(bitmap);g.SmoothingMode=SmoothingMode.None;g.Clear(Color.White);
        for(int y=0;y<N;y++)for(int x=0;x<N;x++)if(m[x,y])g.FillRectangle(Brushes.Black,(x+pad)*scale,(y+pad)*scale,scale,scale);
        return bitmap;
    }
    static byte Multiply(byte a,byte b){int x=a,y=b,z=0;for(int i=0;i<8;i++){if((y&1)!=0)z^=x;y>>=1;x<<=1;if((x&0x100)!=0)x^=0x11d;}return (byte)z;}
}

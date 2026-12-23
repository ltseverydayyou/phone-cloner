using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text;
namespace Vyperia.PhoneCloner;

internal sealed class Wire : IDisposable
{
    internal const int Max = 262144;
    const int Magic = 0x56504331;
    readonly Stream stream;
    readonly AesGcm encrypt, decrypt;
    readonly byte[] sendBuffer = new byte[Max + 20], receiveBuffer = new byte[Max + 16];
    long sendSeq, recvSeq;
    Wire(Stream stream, byte[] sendKey, byte[] receiveKey)
    {
        this.stream = stream;
        encrypt = new(sendKey, 16); decrypt = new(receiveKey, 16);
    }
    static byte[] Join(params byte[][] arrays) => arrays.SelectMany(x => x).ToArray();
    static byte[] Mac(byte[] key, byte[] input) => HMACSHA256.HashData(key, input);
    static byte[] Header()
    {
        byte[] b = new byte[4]; BinaryPrimitives.WriteInt32BigEndian(b, Magic); return b;
    }
    static byte[] Read(Stream s, int n) { byte[] b = new byte[n]; s.ReadExactly(b); return b; }
    static void CheckHeader(Stream s)
    {
        if (BinaryPrimitives.ReadInt32BigEndian(Read(s, 4)) != Magic) throw new IOException("Incompatible peer.");
    }
    internal static Wire Connect(Stream s, byte[] secret, bool client)
    {
        if (secret.Length != 32) throw new IOException("Pairing key is incomplete.");
        byte[] c, r;
        if(client) {
            c = RandomNumberGenerator.GetBytes(32); s.Write(Join(Header(), c)); s.Flush(); CheckHeader(s); r = Read(s, 32);
        } else {
            CheckHeader(s); c = Read(s,32); r = RandomNumberGenerator.GetBytes(32); s.Write(Join(Header(),r)); s.Flush();
        }
        byte[] challenge = Join(c,r);
        byte[] prk = Mac(SHA256.HashData(challenge),secret);
        byte[] ck = Mac(prk,Join(Encoding.UTF8.GetBytes("VPC1 sender"),new byte[]{1}));
        byte[] sk = Mac(prk,Join(Encoding.UTF8.GetBytes("VPC1 receiver"),new byte[]{1}));
        try {
            byte[] mine=Mac(client?ck:sk,challenge), expected=Mac(client?sk:ck,challenge);
            if(client) { s.Write(mine); s.Flush(); }
            if(!CryptographicOperations.FixedTimeEquals(Read(s,32),expected)) throw new IOException("Pairing code does not match.");
            if(!client) { s.Write(mine); s.Flush(); }
            return new Wire(s,client?ck:sk,client?sk:ck);
        } finally { CryptographicOperations.ZeroMemory(prk); CryptographicOperations.ZeroMemory(ck); CryptographicOperations.ZeroMemory(sk); }
    }
    static void Record(long seq, Span<byte> nonce, Span<byte> aad)
    {
        if(seq<0) throw new IOException("Session limit reached.");
        nonce.Clear(); BinaryPrimitives.WriteInt64BigEndian(nonce[4..],seq);
        nonce.CopyTo(aad); BinaryPrimitives.WriteInt32BigEndian(aad,Magic);
    }
    internal void Write(ReadOnlySpan<byte> data)
    {
        if(data.Length<1 || data.Length>Max) throw new IOException("Invalid record size.");
        Span<byte> nonce=stackalloc byte[12],aad=stackalloc byte[12]; Record(sendSeq++,nonce,aad);
        BinaryPrimitives.WriteInt32BigEndian(sendBuffer,data.Length+16);
        encrypt.Encrypt(nonce,data,sendBuffer.AsSpan(4,data.Length),sendBuffer.AsSpan(4+data.Length,16),aad);
        stream.Write(sendBuffer,0,data.Length+20);
    }
    internal int ReadInto(Span<byte> destination)
    {
        Span<byte> h=stackalloc byte[4]; stream.ReadExactly(h);
        int size=BinaryPrimitives.ReadInt32BigEndian(h);
        if(size<17 || size>Max+16 || size-16>destination.Length) throw new IOException("Invalid record size.");
        stream.ReadExactly(receiveBuffer.AsSpan(0,size));
        Span<byte> nonce=stackalloc byte[12],aad=stackalloc byte[12]; Record(recvSeq++,nonce,aad);
        decrypt.Decrypt(nonce,receiveBuffer.AsSpan(0,size-16),receiveBuffer.AsSpan(size-16,16),destination[..(size-16)],aad);
        return size-16;
    }
    internal void Text(string s) { Write(Encoding.UTF8.GetBytes(s)); stream.Flush(); }
    internal string Text() { byte[] data=new byte[Max]; return Encoding.UTF8.GetString(data,0,ReadInto(data)); }
    public void Dispose() { encrypt.Dispose(); decrypt.Dispose(); CryptographicOperations.ZeroMemory(sendBuffer); CryptographicOperations.ZeroMemory(receiveBuffer); }
}

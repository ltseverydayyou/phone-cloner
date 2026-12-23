using System.Runtime.InteropServices;
using System.Diagnostics;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
namespace Vyperia.PhoneCloner;

internal static class Program
{
    [STAThread] static void Main(string[] args)
    {
        if(args.Length>0 && args[0]=="--test"){Environment.ExitCode=ProtocolTest.Run(args);return;}
        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
        Application.Run(new MainForm());
    }
}
internal sealed class MainForm:Form
{
    static readonly Color Bg=Color.FromArgb(15,18,29),Card=Color.FromArgb(26,31,46),Ink=Color.FromArgb(232,237,251),Muted=Color.FromArgb(157,171,197),Accent=Color.FromArgb(106,91,224);
    readonly TextBox pairing=new(){Multiline=true,Height=54,ScrollBars=ScrollBars.Vertical};
    readonly TextBox receivedCode=new(){ReadOnly=true,Multiline=true,Height=54,ScrollBars=ScrollBars.Vertical};
    readonly ListBox sources=new(){Height=100};
    readonly ComboBox addresses=new(){DropDownStyle=ComboBoxStyle.DropDownList};
    readonly Label destination=new(){AutoSize=true},status=new(){AutoSize=false},summary=new(){AutoSize=true};
    readonly ProgressBar bar=new(){Maximum=1000};
    Form? qrWindow; readonly Button qr=new(); readonly Button send=new(),receive=new(),cancel=new(),copy=new(),open=new(),files=new(),folders=new(),clear=new(),choose=new(),refresh=new(),hotspot=new();
    string target=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments),"Vyperia Phone Cloner");
    CancellationTokenSource? active;
    long lastUpdate;
    string? lastFolder;
    readonly FlowLayoutPanel controls=new(){FlowDirection=FlowDirection.LeftToRight,AutoSize=true,WrapContents=true,Dock=DockStyle.Fill};
    internal MainForm()
    {
        Text="Vyperia Phone Cloner | Windows v1.0.0"; MinimumSize=new(800,710);ClientSize=new(960,760);StartPosition=FormStartPosition.CenterScreen;
        Font=new("Segoe UI",10);BackColor=Bg;ForeColor=Ink;AutoScaleMode=AutoScaleMode.Dpi;
        var top=new TableLayoutPanel{Dock=DockStyle.Fill,Padding=new Padding(28,20,28,20),ColumnCount=1,RowCount=4};
        top.RowStyles.Add(new(SizeType.Absolute,83));top.RowStyles.Add(new(SizeType.Percent,100));top.RowStyles.Add(new(SizeType.Absolute,96));top.RowStyles.Add(new(SizeType.Absolute,32));Controls.Add(top);
        var title=new Panel{Dock=DockStyle.Fill};
        title.Controls.Add(new Label{Text="VYPERIA  /  DEVICE TRANSFER",ForeColor=Muted,Font=new("Segoe UI Semibold",11),Dock=DockStyle.Top,Height=23});
        var headline=new Label{Text="Move everything that matters.",ForeColor=Ink,Font=new("Segoe UI Semibold",25),Dock=DockStyle.Bottom,Height=52};
        title.Controls.Add(headline);top.Controls.Add(title,0,0);
        var cards=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2,RowCount=1};cards.ColumnStyles.Add(new(SizeType.Percent,50));cards.ColumnStyles.Add(new(SizeType.Percent,50));top.Controls.Add(cards,0,1);
        var left=CardPanel();var right=CardPanel();cards.Controls.Add(left,0,0);cards.Controls.Add(right,1,0);
        Add(left,Heading("01   Send files"));Add(left,Sub("Start Receive on the other device. Paste its pairing code below."));
        StyleBox(pairing);Add(left,pairing);
        Add(left,Buttons((hotspot,"Join hotspot"),(files,"+ Files"),(folders,"+ Folder"),(clear,"Clear")));
        StyleBox(sources);Add(left,sources);
        StyleButton(send,"Send selected files",true); Add(left,send);
        Add(right,Heading("02   Receive files"));Add(right,Sub("Connect devices to the same Wi-Fi or hotspot. Choose the network address."));
        addresses.BackColor=Card;addresses.ForeColor=Ink;Add(right,addresses);
        Add(right,Buttons((refresh,"Refresh addresses"),(choose,"Save location")));
        destination.ForeColor=Muted;destination.MaximumSize=new(380,0);destination.Text=target;Add(right,destination);
        StyleButton(receive,"Start receiving",true);Add(right,receive);
        StyleBox(receivedCode);Add(right,receivedCode);
        Add(right,Buttons((qr,"Show QR"),(copy,"Copy code"),(open,"Received folder")));
        Add(right,Sub("Paste the copied code into Send on your phone, TV or another PC. Accept only the files you expect."));
        var bottom=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2,RowCount=3,Padding=new(4,12,4,0)};
        bottom.ColumnStyles.Add(new(SizeType.Percent,100));bottom.ColumnStyles.Add(new(SizeType.Absolute,112));
        bottom.RowStyles.Add(new(SizeType.Absolute,40));bottom.RowStyles.Add(new(SizeType.Absolute,20));bottom.RowStyles.Add(new(SizeType.Percent,100));
        status.Text="Ready";status.Dock=DockStyle.Fill;status.AutoEllipsis=true;status.ForeColor=Ink;bottom.Controls.Add(status,0,0);
        StyleButton(cancel,"Cancel",false);cancel.Enabled=false;bottom.Controls.Add(cancel,1,0);bar.Dock=DockStyle.Fill;bottom.SetColumnSpan(bar,2);bottom.Controls.Add(bar,0,1);
        summary.ForeColor=Muted;summary.Text="Encrypted local transfers • No cloud account needed";bottom.Controls.Add(summary,0,2);bottom.SetColumnSpan(summary,2);top.Controls.Add(bottom,0,2);
        top.Controls.Add(new Label{Text="Files only · APKs remain files. Android accounts and protected databases cannot be copied.",ForeColor=Muted,Dock=DockStyle.Fill,AutoEllipsis=true},0,3);
        RefreshAddresses();
        refresh.Click+=(_,_)=>RefreshAddresses();
        files.Click+=(_,_)=>{using var f=new OpenFileDialog{Multiselect=true};if(f.ShowDialog(this)==DialogResult.OK)foreach(var p in f.FileNames)if(!sources.Items.Contains(p))sources.Items.Add(p);};
        folders.Click+=(_,_)=>{using var f=new FolderBrowserDialog();if(f.ShowDialog(this)==DialogResult.OK&&!sources.Items.Contains(f.SelectedPath))sources.Items.Add(f.SelectedPath);};
        clear.Click+=(_,_)=>sources.Items.Clear();
        choose.Click+=(_,_)=>{using var f=new FolderBrowserDialog{SelectedPath=Directory.Exists(target)?target:""};if(f.ShowDialog(this)==DialogResult.OK){target=f.SelectedPath;destination.Text=target;}};
        send.Click+=async(_,_)=>await Send();receive.Click+=async(_,_)=>await Receive();
        cancel.Click+=(_,_)=>active?.Cancel();
        copy.Click+=(_,_)=>{if(receivedCode.TextLength>0)try{Clipboard.SetText(receivedCode.Text);status.Text="Pairing code copied. Share it only with your sending device.";}catch(ExternalException){status.Text="Clipboard busy; try again.";}};
        open.Click+=(_,_)=>{var p=lastFolder??target;if(Directory.Exists(p))Process.Start(new ProcessStartInfo(p){UseShellExecute=true});};
        hotspot.Click+=(_,_)=>JoinHotspot();
        qr.Click+=(_,_)=>ShowQr();FormClosing+=(_,_)=>{active?.Cancel();qrWindow?.Close();};copy.Enabled=false;qr.Enabled=false;
    }
    static FlowLayoutPanel CardPanel(){var p=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true,Padding=new Padding(18),Margin=new Padding(6),BackColor=Card};p.SizeChanged+=(_,_)=>{int w=Math.Max(220,p.ClientSize.Width-56);foreach(Control c in p.Controls){if(c is TextBox or ListBox or ComboBox or Button)c.Width=w;else c.MaximumSize=new Size(w,0);}};return p;}
    static Label Heading(string s)=>new(){Text=s,AutoSize=true,Font=new("Segoe UI Semibold",18),ForeColor=Ink,Margin=new(0,0,0,10)};
    static Label Sub(string s)=>new(){Text=s,AutoSize=true,MaximumSize=new(385,0),ForeColor=Muted,Margin=new(0,0,0,8)};
    static void Add(FlowLayoutPanel p,Control c) {c.Margin=new Padding(0,0,0,8); if(c is TextBox or ListBox or ComboBox or Button)c.Width=Math.Max(230,p.ClientSize.Width-42);p.Controls.Add(c);}
    static void StyleButton(Button b,string label,bool primary) {b.Text=label;b.AutoSize=true;b.MinimumSize=new(68,32);b.FlatStyle=FlatStyle.Flat;b.FlatAppearance.BorderSize=0;b.BackColor=primary?Accent:Color.FromArgb(40,47,65);b.ForeColor=Ink;b.Cursor=Cursors.Hand;b.Margin=new Padding(0,0,5,4);}
    static FlowLayoutPanel Buttons(params (Button,string)[] items){var p=new FlowLayoutPanel{AutoSize=true,WrapContents=true,MaximumSize=new(385,0),Margin=new(0,0,0,6)};foreach(var (b,s) in items){StyleButton(b,s,false);p.Controls.Add(b);}return p;}
    static void StyleBox(Control c){c.BackColor=Color.FromArgb(16,21,34);c.ForeColor=Ink;if(c is TextBox t)t.BorderStyle=BorderStyle.FixedSingle;if(c is ListBox l)l.BorderStyle=BorderStyle.FixedSingle;}
    void RefreshAddresses(){
        addresses.Items.Clear();
        foreach(var ni in NetworkInterface.GetAllNetworkInterfaces().Where(n=>n.OperationalStatus==OperationalStatus.Up&&n.NetworkInterfaceType!=NetworkInterfaceType.Loopback)) {
            foreach(var u in ni.GetIPProperties().UnicastAddresses.Where(x=>x.Address.AddressFamily==AddressFamily.InterNetwork&&!IPAddress.IsLoopback(x.Address)))addresses.Items.Add(new NetworkChoice(ni.Name,u.Address));
        }
        if(addresses.Items.Count>0)addresses.SelectedIndex=0;
    }
    record NetworkChoice(string Network,IPAddress Address){public override string ToString()=>$"{Network}  ·  {Address}";}
    void Busy(bool busy){
        foreach(var c in new Control[]{send,receive,choose,refresh,files,folders,clear,hotspot,pairing,sources,addresses})c.Enabled=!busy;
        cancel.Enabled=busy;copy.Enabled=busy&&receivedCode.TextLength>0;qr.Enabled=copy.Enabled;
        if(!busy){receivedCode.Clear();qrWindow?.Close();}
    }
    void Progress(Update u){
        long now=Environment.TickCount64;if(now-lastUpdate<100&&u.Count!=u.Files)return;lastUpdate=now;
        if(IsDisposed)return; BeginInvoke(()=>{if(active==null)return;status.Text=u.Status;bar.Value=u.Total>0?(int)Math.Clamp(u.Bytes/(double)u.Total*1000,0,1000):0; summary.Text=$"{u.Count}/{u.Files} files  ·  {Format(u.Bytes)} / {Format(u.Total)}";});
    }
    static string Format(long bytes)=>bytes>=1073741824?$"{bytes/1073741824d:F2} GB":bytes>=1048576?$"{bytes/1048576d:F1} MB":$"{bytes/1024d:F1} KB";
    void ShowQr(){
        if(qrWindow!=null){qrWindow.Activate();return;} if(receivedCode.TextLength==0)return;
        var image=PairQr.Image(receivedCode.Text); var w=new Form{Text="Scan on sending device",ClientSize=new Size(310,330),StartPosition=FormStartPosition.CenterParent,FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false,BackColor=Bg,ForeColor=Ink};
        var picture=new PictureBox{Image=image,SizeMode=PictureBoxSizeMode.CenterImage,Dock=DockStyle.Fill}; w.Controls.Add(picture);w.Controls.Add(new Label{Text="Open Send on your phone and scan this code.",Dock=DockStyle.Bottom,Height=54,TextAlign=ContentAlignment.MiddleCenter});qrWindow=w;w.FormClosed+=(_,_)=>{image.Dispose();qrWindow=null;};w.Show(this);
    }
    void JoinHotspot(){
        try{
            var p=Pair.Parse(pairing.Text);
            if(p.Wifi.Length==0){MessageBox.Show(this,"This pairing code uses ordinary Wi-Fi. Connect both devices to the same network or existing hotspot.");return;}
            using var dialog=new Form{Text="Connect to phone hotspot",Size=new(480,240),StartPosition=FormStartPosition.CenterParent,BackColor=Bg,ForeColor=Ink,Font=Font};
            var panel=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,Padding=new(20),WrapContents=false};
            panel.Controls.Add(Sub("Open Windows Wi-Fi settings, select this temporary network and enter the password. Then return and press Send."));
            panel.Controls.Add(new TextBox{ReadOnly=true,Text=p.Wifi,Width=400});panel.Controls.Add(new TextBox{ReadOnly=true,Text=p.Password,Width=400,UseSystemPasswordChar=true});
            var reveal=new CheckBox{Text="Show password",AutoSize=true};reveal.CheckedChanged+=(_,_)=>((TextBox)panel.Controls[2]).UseSystemPasswordChar=!reveal.Checked;panel.Controls.Add(reveal);
            var settings=new Button();StyleButton(settings,"Open Wi-Fi settings",true);settings.Click+=(_,_)=>Process.Start(new ProcessStartInfo("ms-settings:network-wifi"){UseShellExecute=true});panel.Controls.Add(settings);dialog.Controls.Add(panel);dialog.ShowDialog(this);
            CryptographicOperations.ZeroMemory(p.Key);
        }catch(Exception e){MessageBox.Show(this,e.Message);}
    }
    async Task Send(){
        if(active!=null)return;
        Pair p;try{p=Pair.Parse(pairing.Text);}catch(Exception e){status.Text=e.Message;return;}
        var selected=sources.Items.Cast<string>().ToArray();if(selected.Length==0){status.Text="Choose files or folders first.";return;}
        active=new();var token=active.Token;Busy(true);bar.Value=0;status.Text="Preparing files…";
        try{
            int count=await Task.Run(async()=>{
                var list=Transfer.Collect(selected,token);
                using var client=new TcpClient(AddressFamily.InterNetwork){NoDelay=true,ReceiveTimeout=45000,SendTimeout=45000};
                using var registration=token.Register(client.Dispose);
                using(var timeout=CancellationTokenSource.CreateLinkedTokenSource(token)){timeout.CancelAfter(TimeSpan.FromSeconds(15));await client.ConnectAsync(p.Host,p.Port,timeout.Token);}
                using var stream=client.GetStream();using var wire=Wire.Connect(stream,p.Key,true);
                client.ReceiveTimeout=360000;client.SendTimeout=360000;
                return Transfer.Send(wire,list,Progress,token);
            },token);
            if(count>0)bar.Value=1000;status.Text=$"Sent {count} verified files.";summary.Text="Transfer complete";
        }catch(Exception e){status.Text=token.IsCancellationRequested?"Cancelled.":e is OperationCanceledException?"Could not connect before timeout.":e.Message;}
        finally{CryptographicOperations.ZeroMemory(p.Key);active.Dispose();active=null;Busy(false);}
    }
    async Task Receive(){
        if(active!=null)return;if(addresses.SelectedItem is not NetworkChoice network){status.Text="Connect to Wi-Fi or Ethernet and refresh addresses.";return;}
        active=new();var token=active.Token;Busy(true);bar.Value=0;
        byte[] key=RandomNumberGenerator.GetBytes(32);
        var listener=new TcpListener(network.Address,0);string dest=target;
        try{
            listener.Start(4);receivedCode.Text=Pair.Code(network.Address,((IPEndPoint)listener.LocalEndpoint).Port,key);
            copy.Enabled=true;qr.Enabled=true;status.Text="Waiting for sender…";
            using var listening=token.Register(listener.Stop);
            var result=await Task.Run(async()=>{
                for(int attempts=0;attempts<8;attempts++){
                    using var client=await listener.AcceptTcpClientAsync(token);
                    using var close=token.Register(client.Dispose);
                    client.NoDelay=true;client.ReceiveTimeout=15000;client.SendTimeout=15000;
                    using var stream=client.GetStream();Wire wire;
                    try{wire=Wire.Connect(stream,key,false);}catch(Exception) when(!token.IsCancellationRequested){continue;}
                    listener.Stop();client.ReceiveTimeout=360000;client.SendTimeout=360000;
                    using(wire){return Transfer.Receive(wire,dest,(name,rows)=>(HashSet<string>)Invoke(()=>Approve(name,rows,token)),Progress,token);}
                }
                throw new IOException("Too many invalid pairing attempts. Start receiving again.");
            },token);
            lastFolder=result.Folder;bar.Value=1000;status.Text=$"Received {result.Count} verified files.";summary.Text="Saved in "+Path.GetFileName(result.Folder);
        }catch(Exception e){status.Text=token.IsCancellationRequested?"Cancelled.":e.Message;}
        finally{listener.Stop();CryptographicOperations.ZeroMemory(key);active.Dispose();active=null;Busy(false);}
    }
    HashSet<string> Approve(string sender,List<Entry> rows,CancellationToken token){
        qrWindow?.Close(); using var d=new Form{Text="Approve incoming files",ClientSize=new(564,460),StartPosition=FormStartPosition.CenterParent,BackColor=Bg,ForeColor=Ink,Font=Font,MinimumSize=new(500,400)};
        var p=new TableLayoutPanel{Dock=DockStyle.Fill,Padding=new(18),ColumnCount=1,RowCount=5};p.RowStyles.Add(new(SizeType.Absolute,52));p.RowStyles.Add(new(SizeType.Absolute,96));p.RowStyles.Add(new(SizeType.Percent,100));p.RowStyles.Add(new(SizeType.Absolute,30));p.RowStyles.Add(new(SizeType.Absolute,42));d.Controls.Add(p);
        p.Controls.Add(new Label{Text=$"{sender} wants to send {rows.Count} files ({Format(rows.Sum(x=>x.size))}).",Dock=DockStyle.Fill,AutoEllipsis=true},0,0);
        var kinds=new CheckedListBox{Dock=DockStyle.Fill,ForeColor=Ink,BackColor=Card,CheckOnClick=true};
        var maps=rows.GroupBy(x=>x.kind).ToArray();
        foreach(var g in maps)kinds.Items.Add($"{g.Key} · {g.Count()} files · {Format(g.Sum(x=>x.size))}",true);
        p.Controls.Add(kinds,0,1);var preview=new ListBox{Dock=DockStyle.Fill,ForeColor=Ink,BackColor=Card,HorizontalScrollbar=true};
        foreach(var f in rows.Take(200))preview.Items.Add($"{f.path}  ·  {Format(f.size)}");if(rows.Count>200)preview.Items.Add($"…and {rows.Count-200} additional files");p.Controls.Add(preview,0,2);
        p.Controls.Add(new Label{Text="Nothing is installed or executed. Only approved files are written.",ForeColor=Muted,Dock=DockStyle.Fill},0,3);
        var yes=new Button{DialogResult=DialogResult.OK};var no=new Button{DialogResult=DialogResult.Cancel};p.Controls.Add(Buttons((yes,"Accept selected"),(no,"Decline")),0,4);d.AcceptButton=yes;d.CancelButton=no;
        using var timer=new System.Windows.Forms.Timer{Interval=250};timer.Tick+=(_,_)=>{if(token.IsCancellationRequested)d.Close();};timer.Start();
        return d.ShowDialog(this)==DialogResult.OK?new HashSet<string>(kinds.CheckedIndices.Cast<int>().Select(i=>maps[i].Key)):new();
    }
}

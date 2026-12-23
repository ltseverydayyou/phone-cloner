using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Microsoft.Win32;

namespace Vyperia.PhoneCloner;

public partial class MainWindow : Window
{
    string target=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments),"Vyperia Phone Cloner");
    CancellationTokenSource? active;
    long lastUpdate;
    string? lastFolder;
    Window? qrWindow;
    readonly string motionFile=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Vyperia Phone Cloner","motion.pref");
    bool closing;
    static Brush Brush(string hex)=>new SolidColorBrush((Color)ColorConverter.ConvertFromString(hex));
    bool Animate => SystemParameters.ClientAreaAnimation && MotionToggle?.IsChecked==true && active==null;
    [DllImport("dwmapi.dll")] static extern int DwmSetWindowAttribute(IntPtr hwnd,int attr,ref int value,int size);

    public MainWindow()
    {
        InitializeComponent();
        SourceInitialized+=(_,_)=>{try { var hwnd=new WindowInteropHelper(this).Handle;int enable=1;DwmSetWindowAttribute(hwnd,20,ref enable,4);int bg=0x00120909;DwmSetWindowAttribute(hwnd,35,ref bg,4);}catch{}};
        Loaded+=(_,_)=>{
            DeviceLabel.Text=Environment.MachineName.ToUpperInvariant()+"  ·  WINDOWS";
            Destination.Text=target;RefreshAddresses();
            try{if(File.Exists(motionFile))MotionToggle.IsChecked=File.ReadAllText(motionFile).Trim()!="off";}catch(IOException){}catch(UnauthorizedAccessException){}
            Navigate(HomePane,HomeNav);
        };
        SizeChanged+=(_,_)=>{bool compact=ActualHeight<630;HeroGrid.MinHeight=compact?118:176;HeroHeading.FontSize=compact?31:40;HeroArt.MaxHeight=compact?100:154;};
        Closing+=(_,_)=>{closing=true;active?.Cancel();qrWindow?.Close();};
    }
    void MotionChanged(object sender,RoutedEventArgs e)
    {
        if(!IsLoaded)return;
        try{Directory.CreateDirectory(Path.GetDirectoryName(motionFile)!);File.WriteAllText(motionFile,MotionToggle.IsChecked==true?"on":"off");}catch(IOException){}catch(UnauthorizedAccessException){}
        StopPackets();if(HomePane.Visibility==Visibility.Visible)PlayPackets();
    }
    void StopPackets(){foreach(var p in new FrameworkElement[]{Packet1,Packet2,Packet3})if(p.RenderTransform is TranslateTransform t){t.BeginAnimation(TranslateTransform.XProperty,null);t.X=0;}}
    void PlayPackets()
    {
        if(!Animate)return;
        int delay=0;
        foreach(var p in new FrameworkElement[]{Packet1,Packet2,Packet3})
        {
            var a=new DoubleAnimation(0,59,TimeSpan.FromSeconds(1.7)){BeginTime=TimeSpan.FromMilliseconds(delay),RepeatBehavior=new RepeatBehavior(4),EasingFunction=new QuadraticEase{EasingMode=EasingMode.EaseInOut},FillBehavior=FillBehavior.Stop};
            ((TranslateTransform)p.RenderTransform).BeginAnimation(TranslateTransform.XProperty,a);
            delay+=330;
        }
    }
    void Navigate(FrameworkElement pane,Button nav)
    {
        foreach(var p in new FrameworkElement[]{HomePane,SendPane,ReceivePane,SettingsPane})
        {
            p.BeginAnimation(OpacityProperty,null);p.Opacity=1;p.RenderTransform=Transform.Identity;
            p.Visibility=ReferenceEquals(p,pane)?Visibility.Visible:Visibility.Collapsed;
        }
        foreach(var b in new[]{HomeNav,SendNav,ReceiveNav,SettingsNav})
        {
            b.Background=Brush(ReferenceEquals(b,nav)?"#3B2E5B":"#171625");b.BorderBrush=Brush(ReferenceEquals(b,nav)?"#67548A":"#171625");
            b.Foreground=Brush(ReferenceEquals(b,nav)?"#E0D2FF":"#B8B4D1");
        }
        PaneScroll.ScrollToTop();StopPackets();
        if(Animate){
            var translation=new TranslateTransform(0,9);pane.RenderTransform=translation;
            var ease=new QuadraticEase{EasingMode=EasingMode.EaseOut};
            pane.BeginAnimation(OpacityProperty,new DoubleAnimation(.25,1,TimeSpan.FromMilliseconds(240)){EasingFunction=ease});
            translation.BeginAnimation(TranslateTransform.YProperty,new DoubleAnimation(9,0,TimeSpan.FromMilliseconds(260)){EasingFunction=ease});
        }
        if(pane==HomePane)PlayPackets();
    }
    void GoHome(object s,RoutedEventArgs e)=>Navigate(HomePane,HomeNav);
    void GoSend(object s,RoutedEventArgs e)=>Navigate(SendPane,SendNav);
    void GoReceive(object s,RoutedEventArgs e)=>Navigate(ReceivePane,ReceiveNav);
    void GoSettings(object s,RoutedEventArgs e)=>Navigate(SettingsPane,SettingsNav);
    void RefreshNetworks(object s,RoutedEventArgs e)=>RefreshAddresses();
    void RefreshAddresses()
    {
        var old=(Addresses.SelectedItem as NetworkChoice)?.Address;
        Addresses.Items.Clear();
        foreach(var ni in NetworkInterface.GetAllNetworkInterfaces().Where(n=>n.OperationalStatus==OperationalStatus.Up&&n.NetworkInterfaceType!=NetworkInterfaceType.Loopback)) {
            foreach(var u in ni.GetIPProperties().UnicastAddresses.Where(x=>x.Address.AddressFamily==AddressFamily.InterNetwork&&!IPAddress.IsLoopback(x.Address)))Addresses.Items.Add(new NetworkChoice(ni.Name,u.Address));
        }
        if(Addresses.Items.Count>0)Addresses.SelectedItem=Addresses.Items.Cast<NetworkChoice>().FirstOrDefault(n=>Equals(n.Address,old))??Addresses.Items[0];
        HomeNetwork.Text=Addresses.Items.Count>0?"Local network available":"Connect to Wi-Fi or Ethernet";
    }
    public record SelectedPath(string Name,string Path);
    record NetworkChoice(string Network,IPAddress Address){public override string ToString()=>$"{Network}  ·  {Address}";}
    void SelectFiles(object s,RoutedEventArgs e){var f=new OpenFileDialog{Multiselect=true};if(f.ShowDialog(this)==true)AddSelection(f.FileNames);}
    void SelectFolders(object s,RoutedEventArgs e){var f=new OpenFolderDialog{Multiselect=true};if(f.ShowDialog(this)==true)AddSelection(f.FolderNames);}
    void ClearSelection(object s,RoutedEventArgs e){Sources.Items.Clear();UpdateSelection();}
    void RemoveSelection(object s,RoutedEventArgs e){if(Sources.SelectedItem is object p)Sources.Items.Remove(p);UpdateSelection();}
    void AddSelection(IEnumerable<string> items){foreach(var path in items)if(!Sources.Items.Cast<SelectedPath>().Any(f=>string.Equals(f.Path,path,StringComparison.OrdinalIgnoreCase)))Sources.Items.Add(new SelectedPath(Path.GetFileName(Path.TrimEndingDirectorySeparator(path)),path));UpdateSelection();}
    void UpdateSelection(){HomeCount.Text=Sources.Items.Count.ToString();SelectionHint.Text=Sources.Items.Count==0?"No items selected":$"{Sources.Items.Count} selected items"; }
    void DragFiles(object s,DragEventArgs e){e.Effects=active==null&&e.Data.GetDataPresent(DataFormats.FileDrop)?DragDropEffects.Copy:DragDropEffects.None;e.Handled=true;}
    void DropFiles(object s,DragEventArgs e){if(active==null&&e.Data.GetData(DataFormats.FileDrop) is string[] files)AddSelection(files);e.Handled=true;}
    void ChooseDestination(object s,RoutedEventArgs e)
    {
        var f=new OpenFolderDialog{InitialDirectory=Directory.Exists(target)?target:Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments)};
        if(f.ShowDialog(this)==true){target=f.FolderName;Destination.Text=target;}
    }
    void OpenDestination(object s,RoutedEventArgs e)
    {
        try{var p=lastFolder??target;if(!Directory.Exists(p)){StatusText.Text="No received folder yet. Start receiving to create it.";return;}Process.Start(new ProcessStartInfo(p){UseShellExecute=true});}
        catch(Exception ex){StatusText.Text=ex.Message;}
    }
    void CopyCode(object s,RoutedEventArgs e){if(ReceivedCode.Text.Length>0)try{Clipboard.SetText(ReceivedCode.Text);StatusText.Text="Pairing code copied. Share it only with the sending device.";}catch(ExternalException){StatusText.Text="Clipboard busy; try again.";}}
    void CancelTransfer(object s,RoutedEventArgs e)=>active?.Cancel();
    void Busy(bool busy)
    {
        foreach(var c in new Control[]{SendButton,ReceiveButton,ChooseButton,RefreshButton,AddFiles,AddFolders,ClearFiles,RemoveFile,JoinHotspotButton,Pairing,Sources,Addresses})c.IsEnabled=!busy;
        CancelButton.IsEnabled=busy;CopyButton.IsEnabled=busy&&ReceivedCode.Text.Length>0;QrButton.IsEnabled=CopyButton.IsEnabled;
        if(!busy){ReceivedCode.Clear();QrArt.Source=null;QrPlaceholder.Visibility=Visibility.Visible;QrFrame.Visibility=Visibility.Collapsed;qrWindow?.Close();}
        else{StopPackets();Progress.Visibility=Visibility.Visible;}
    }
    void ReportProgress(Update u)
    {
        long now=Environment.TickCount64;if(now-lastUpdate<100&&u.Count!=u.Files)return;lastUpdate=now;
        if(closing)return;
        var current=active;
        Dispatcher.BeginInvoke(()=>{if(closing||active==null||active!=current)return;StatusText.Text=u.Status;Progress.Value=u.Total>0?Math.Clamp(u.Bytes/(double)u.Total*1000,0,1000):0;SummaryText.Text=$"{u.Count}/{u.Files} files  ·  {Format(u.Bytes)} / {Format(u.Total)}";});
    }
    static string Format(long bytes)=>bytes>=1073741824?$"{bytes/1073741824d:F2} GB":bytes>=1048576?$"{bytes/1048576d:F1} MB":$"{bytes/1024d:F1} KB";
    static BitmapSource GenerateQr(string code)
    {
        using var bitmap=PairQr.Image(code);using var stream=new MemoryStream();bitmap.Save(stream,System.Drawing.Imaging.ImageFormat.Png);stream.Position=0;
        var image=new BitmapImage();image.BeginInit();image.CacheOption=BitmapCacheOption.OnLoad;image.StreamSource=stream;image.EndInit();image.Freeze();return image;
    }
    Window Dialog(string title,double width,double height)
    {
        var d=new Window{Title=title,Width=width,Height=height,Owner=this,WindowStartupLocation=WindowStartupLocation.CenterOwner,Background=Brush("#141424"),Foreground=Brush("#F4F2FF"),FontFamily=FontFamily,FontSize=14,ResizeMode=ResizeMode.NoResize};
        d.Resources.MergedDictionaries.Add(Resources);d.SourceInitialized+=(_,_)=>{try{var hwnd=new WindowInteropHelper(d).Handle;int dark=1;DwmSetWindowAttribute(hwnd,20,ref dark,4);}catch{}};
        return d;
    }
    TextBlock Heading(string text)=>new(){Text=text,FontSize=23,FontWeight=FontWeights.SemiBold,Margin=new Thickness(0,0,0,8),TextWrapping=TextWrapping.Wrap};
    TextBlock Hint(string text)=>new(){Text=text,Style=(Style)FindResource("Hint"),Margin=new Thickness(0,0,0,12)};
    Button Action(string text,Action click,string? style=null)
    {
        var b=new Button{Content=text,Margin=new Thickness(0,6,8,0)};if(style!=null)b.Style=(Style)FindResource(style);b.Click+=(_,_)=>click();return b;
    }
    void ShowQr(object s,RoutedEventArgs e)
    {
        if(qrWindow!=null){qrWindow.Activate();return;}if(QrArt.Source==null)return;
        var w=Dialog("Scan on sending device",360,400);var p=new StackPanel{Margin=new Thickness(20)};
        p.Children.Add(Heading("Scan to connect."));p.Children.Add(Hint("Open Send on your phone and scan this private code."));
        var picture=new Image{Source=QrArt.Source,Stretch=Stretch.Uniform,Width=246,Height=246};RenderOptions.SetBitmapScalingMode(picture,BitmapScalingMode.NearestNeighbor);
        p.Children.Add(new Border{Background=Brush("#FFFFFF"),CornerRadius=new CornerRadius(10),Padding=new Thickness(4),HorizontalAlignment=HorizontalAlignment.Center,Child=picture});w.Content=p;
        qrWindow=w;w.Closed+=(_,_)=>qrWindow=null;w.Show();
    }
    void JoinHotspot(object s,RoutedEventArgs e)
    {
        Pair? p=null;
        try{
            p=Pair.Parse(Pairing.Text);
            if(p.Wifi.Length==0){StatusText.Text="This code uses ordinary Wi-Fi. Connect both devices to the same network.";return;}
            var d=Dialog("Connect to phone hotspot",470,345);var panel=new StackPanel{Margin=new Thickness(22)};panel.Children.Add(Heading("Join direct Wi-Fi"));
            panel.Children.Add(Hint("Open Windows Wi-Fi settings, select the receiver's temporary hotspot and return here to send."));
            panel.Children.Add(new TextBox{IsReadOnly=true,Text=p.Wifi,Margin=new Thickness(0,0,0,8)});
            var pass=new TextBox{IsReadOnly=true,Text=new string('•',Math.Max(8,p.Password.Length)),Margin=new Thickness(0,0,0,7)};
            panel.Children.Add(pass);var reveal=new CheckBox{Content="Show hotspot password"};reveal.Checked+=(_,_)=>pass.Text=p.Password;reveal.Unchecked+=(_,_)=>pass.Text=new string('•',Math.Max(8,p.Password.Length));panel.Children.Add(reveal);
            var actions=new WrapPanel();actions.Children.Add(Action("Open Wi-Fi settings",()=>Process.Start(new ProcessStartInfo("ms-settings:network-wifi"){UseShellExecute=true}),"PrimaryButton"));actions.Children.Add(Action("Done",()=>d.Close()));panel.Children.Add(actions);d.Content=panel;d.ShowDialog();
        }catch(Exception ex){StatusText.Text=ex.Message;}
        finally{if(p!=null)CryptographicOperations.ZeroMemory(p.Key);}
    }
    async void StartSend(object s,RoutedEventArgs e)=>await Send();
    async Task Send()
    {
        if(active!=null)return;
        Pair p;try{p=Pair.Parse(Pairing.Text);}catch(Exception e){StatusText.Text=e.Message;return;}
        var selected=Sources.Items.Cast<SelectedPath>().Select(x=>x.Path).ToArray();if(selected.Length==0){StatusText.Text="Choose files or folders first.";CryptographicOperations.ZeroMemory(p.Key);return;}
        active=new();var token=active.Token;Busy(true);Progress.Value=0;StatusText.Text="Preparing files…";SummaryText.Text="Reading the selected files.";
        try{
            int count=await Task.Run(async()=>{
                var list=Transfer.Collect(selected,token);
                using var client=new TcpClient(AddressFamily.InterNetwork){NoDelay=true,ReceiveTimeout=45000,SendTimeout=45000};
                using var registration=token.Register(client.Dispose);
                using(var timeout=CancellationTokenSource.CreateLinkedTokenSource(token)){timeout.CancelAfter(TimeSpan.FromSeconds(15));await client.ConnectAsync(p.Host,p.Port,timeout.Token);}
                using var stream=client.GetStream();using var wire=Wire.Connect(stream,p.Key,true);
                client.ReceiveTimeout=360000;client.SendTimeout=360000;
                return Transfer.Send(wire,list,ReportProgress,token);
            },token);
            if(count>0)Progress.Value=1000;StatusText.Text=$"Sent {count} verified files.";SummaryText.Text="Transfer complete";
        }catch(Exception e){StatusText.Text=token.IsCancellationRequested?"Cancelled.":e is OperationCanceledException?"Could not connect before timeout.":e.Message;SummaryText.Text="Transfer ended.";}
        finally{CryptographicOperations.ZeroMemory(p.Key);active.Dispose();active=null;if(!closing)Busy(false);}
    }
    async void StartReceive(object s,RoutedEventArgs e)=>await Receive();
    async Task Receive()
    {
        if(active!=null)return;if(Addresses.SelectedItem is not NetworkChoice network){StatusText.Text="Connect to Wi-Fi or Ethernet and refresh addresses.";return;}
        active=new();var token=active.Token;Busy(true);Progress.Value=0;
        byte[] key=RandomNumberGenerator.GetBytes(32);
        var listener=new TcpListener(network.Address,0);string dest=target;
        try{
            listener.Start(4);ReceivedCode.Text=Pair.Code(network.Address,((IPEndPoint)listener.LocalEndpoint).Port,key);
            QrArt.Source=GenerateQr(ReceivedCode.Text);QrPlaceholder.Visibility=Visibility.Collapsed;QrFrame.Visibility=Visibility.Visible;
            CopyButton.IsEnabled=true;QrButton.IsEnabled=true;StatusText.Text="Waiting for sender…";SummaryText.Text="Scan or paste this code on your other device.";
            using var listening=token.Register(listener.Stop);
            var result=await Task.Run(async()=>{
                for(int attempts=0;attempts<8;attempts++){
                    using var client=await listener.AcceptTcpClientAsync(token);
                    using var close=token.Register(client.Dispose);
                    client.NoDelay=true;client.ReceiveTimeout=15000;client.SendTimeout=15000;
                    using var stream=client.GetStream();Wire wire;
                    try{wire=Wire.Connect(stream,key,false);}catch(Exception) when(!token.IsCancellationRequested){continue;}
                    listener.Stop();client.ReceiveTimeout=360000;client.SendTimeout=360000;
                    using(wire){return Transfer.Receive(wire,dest,(name,rows)=>Dispatcher.Invoke(()=>Approve(name,rows,token)),ReportProgress,token);}
                }
                throw new IOException("Too many invalid pairing attempts. Start receiving again.");
            },token);
            lastFolder=result.Folder;Progress.Value=1000;StatusText.Text=$"Received {result.Count} verified files.";SummaryText.Text="Saved in "+Path.GetFileName(result.Folder);
        }catch(Exception e){StatusText.Text=token.IsCancellationRequested?"Cancelled.":e.Message;SummaryText.Text="Transfer ended.";}
        finally{listener.Stop();CryptographicOperations.ZeroMemory(key);active.Dispose();active=null;if(!closing)Busy(false);}
    }
    HashSet<string> Approve(string sender,List<Entry> rows,CancellationToken token)
    {
        if(closing||token.IsCancellationRequested)return new();
        qrWindow?.Close();var d=Dialog("Approve incoming files",560,550);
        var p=new Grid{Margin=new Thickness(20)};
        p.RowDefinitions.Add(new RowDefinition{Height=GridLength.Auto});
        p.RowDefinitions.Add(new RowDefinition{Height=GridLength.Auto});
        p.RowDefinitions.Add(new RowDefinition{Height=new GridLength(1,GridUnitType.Star)});
        p.RowDefinitions.Add(new RowDefinition{Height=GridLength.Auto});
        p.RowDefinitions.Add(new RowDefinition{Height=GridLength.Auto});
        var head=new StackPanel();head.Children.Add(Heading("Incoming files"));head.Children.Add(Hint($"{sender} wants to send {rows.Count} files ({Format(rows.Sum(x=>x.size))}). Choose the categories you trust."));p.Children.Add(head);
        var kinds=new StackPanel{Margin=new Thickness(0,0,0,12)};var maps=rows.GroupBy(x=>x.kind).ToArray();var checks=new List<(string,CheckBox)>();
        foreach(var g in maps){var box=new CheckBox{Content=$"{g.Key}  ·  {g.Count()} files  ·  {Format(g.Sum(x=>x.size))}",IsChecked=true};checks.Add((g.Key,box));kinds.Children.Add(box);}Grid.SetRow(kinds,1);p.Children.Add(kinds);
        var preview=new ListBox{HorizontalContentAlignment=HorizontalAlignment.Stretch};foreach(var f in rows.Take(200))preview.Items.Add($"{f.path}  ·  {Format(f.size)}");if(rows.Count>200)preview.Items.Add($"…and {rows.Count-200} additional files");Grid.SetRow(preview,2);p.Children.Add(preview);
        var explanation=Hint("Nothing is installed or executed. Only approved files are written.");explanation.Margin=new Thickness(0,12,0,8);Grid.SetRow(explanation,3);p.Children.Add(explanation);
        var controls=new WrapPanel{HorizontalAlignment=HorizontalAlignment.Right};var no=Action("Decline",()=>d.DialogResult=false);no.IsCancel=true;controls.Children.Add(no);var yes=Action("Accept selected",()=>d.DialogResult=true,"MintButton");controls.Children.Add(yes);Grid.SetRow(controls,4);p.Children.Add(controls);d.Content=p;
        #if QA
        if(qaApprovalDirectory!=null){d.Loaded+=async (_,_)=>{await Task.Delay(180);CaptureVisual((FrameworkElement)d.Content,Path.Combine(qaApprovalDirectory,"approval.png"));if(d.IsVisible)d.DialogResult=true;};}
        #endif
        using var reg=token.Register(()=>Dispatcher.BeginInvoke(()=>{if(d.IsVisible)d.Close();}));
        return d.ShowDialog()==true?checks.Where(x=>x.Item2.IsChecked==true).Select(x=>x.Item1).ToHashSet():new();
    }
#if QA
    string? qaApprovalDirectory;
    internal async Task RunUiQa(string output)
    {
        try {
            Directory.CreateDirectory(output);await Task.Delay(350); Capture("home");
            string fixture=Path.Combine(output,"fixture.bin");File.WriteAllBytes(fixture,new byte[1024]);AddSelection(new[]{fixture});Navigate(SendPane,SendNav);await Task.Delay(350);Capture("send");
            Navigate(ReceivePane,ReceiveNav);await Task.Delay(350);Capture("receive");
            Addresses.Items.Add(new NetworkChoice("QA loopback",IPAddress.Loopback));Addresses.SelectedIndex=Addresses.Items.Count-1;
            var receiving=Receive();await Task.Delay(500);Capture("receive-qr");active?.Cancel();await receiving;
            // Verify live Windows UI receive with a synthetic fixture only, using the actual listener and approval dialog.
            string previousTarget=target;target=Path.Combine(output,"ui-received");Destination.Text=target;qaApprovalDirectory=output;
            receiving=Receive();await Task.Delay(120);var pair=Pair.Parse(ReceivedCode.Text);
            var sender=Task.Run(()=>{using var client=new TcpClient();client.Connect(pair.Host,pair.Port);using var wire=Wire.Connect(client.GetStream(),pair.Key,true);int count=Transfer.Send(wire,Transfer.Collect(new[]{fixture},CancellationToken.None),_=>{},CancellationToken.None);CryptographicOperations.ZeroMemory(pair.Key);return count;});
            await Task.WhenAll(receiving,sender);if(sender.Result!=1||lastFolder==null||!File.ReadAllBytes(Path.Combine(lastFolder,"fixture.bin")).SequenceEqual(File.ReadAllBytes(fixture)))throw new Exception("WPF receive fixture mismatch");qaApprovalDirectory=null;target=previousTarget;Destination.Text=target;
            // Verify live Windows UI send into a synthetic peer, with no private files.
            string peerRoot=Path.Combine(output,"ui-sent");using var listening=new TcpListener(IPAddress.Loopback,0);listening.Start();byte[] peerKey=RandomNumberGenerator.GetBytes(32);
            Pairing.Text=Pair.Code(IPAddress.Loopback,((IPEndPoint)listening.LocalEndpoint).Port,peerKey);Navigate(SendPane,SendNav);
            var peer=Task.Run(async()=>{using var client=await listening.AcceptTcpClientAsync();using var wire=Wire.Connect(client.GetStream(),peerKey,false);return Transfer.Receive(wire,peerRoot,(n,f)=>new HashSet<string>{"file"},_=>{},CancellationToken.None);});
            await Task.WhenAll(Send(),peer);CryptographicOperations.ZeroMemory(peerKey);if(peer.Result.Count!=1||!File.ReadAllBytes(Path.Combine(peer.Result.Folder,"fixture.bin")).SequenceEqual(File.ReadAllBytes(fixture)))throw new Exception("WPF send fixture mismatch");
            Navigate(SettingsPane,SettingsNav);await Task.Delay(350);Capture("settings");
            Width=800;Height=560;Navigate(HomePane,HomeNav);await Task.Delay(350);Capture("compact"); if(PaneScroll.ScrollableWidth>1)throw new Exception("Horizontal clipping");PaneScroll.ScrollToEnd();await Task.Delay(150);Capture("compact-scroll");
            File.WriteAllText(Path.Combine(output,"ui-qa.txt"),"OK UI snapshots, selection, navigation, native listener, QR, cancellation, compact scrolling and both real WPF transfer directions");
            void Capture(string name){UpdateLayout();CaptureVisual((FrameworkElement)Content,Path.Combine(output,name+".png"));}
        }catch(Exception e){File.WriteAllText(Path.Combine(output,"ui-qa.txt"),e.ToString());Environment.ExitCode=1;}
        finally{Close();}
    }
    static void CaptureVisual(FrameworkElement root,string path){root.UpdateLayout();var bitmap=new RenderTargetBitmap((int)Math.Ceiling(root.ActualWidth),(int)Math.Ceiling(root.ActualHeight),96,96,PixelFormats.Pbgra32);bitmap.Render(root);var png=new PngBitmapEncoder();png.Frames.Add(BitmapFrame.Create(bitmap));using var file=File.Create(path);png.Save(file);}
#endif
}

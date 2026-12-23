namespace Vyperia.PhoneCloner;
internal static class Program
{
    [STAThread] static void Main(string[] args)
    {
        #if QA
        if(args.Length==3 && args[0]=="--test" && args[1]=="ui"){var qa=new System.Windows.Application();var window=new MainWindow{ShowActivated=false,ShowInTaskbar=false,WindowStartupLocation=System.Windows.WindowStartupLocation.Manual,Left=-10000,Top=-10000};window.Loaded+=async (_,_)=>await window.RunUiQa(args[2]);qa.Run(window);return;}
        #endif
        if(args.Length>0 && args[0]=="--test"){Environment.ExitCode=ProtocolTest.Run(args);return;}
        var app=new System.Windows.Application { ShutdownMode=System.Windows.ShutdownMode.OnMainWindowClose };
        app.Run(new MainWindow());
    }
}

using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Windows.Forms;

// Only the locked tray runs here. The packaged desktop remains the sole vault owner.
internal sealed class LockedTray : NativeWindow, IDisposable {
    private const int HotKey = 0x0312;
    private const int Retire = 0x8001;
    private const int NoRepeat = 0x4000;
    private readonly NotifyIcon icon = new NotifyIcon();
    private readonly ContextMenu menu = new ContextMenu();
    private readonly string launcher;
    private readonly int[] shortcuts = new int[4];
    private readonly string workspace;
    private readonly string eventName;
    private Process launching;

    [DllImport("user32.dll")]
    private static extern bool RegisterHotKey(IntPtr window, int id, int modifiers, int key);
    [DllImport("user32.dll")]
    private static extern bool UnregisterHotKey(IntPtr window, int id);
    [DllImport("user32.dll")]
    private static extern bool PostMessage(IntPtr window, int message, IntPtr wParam, IntPtr lParam);

    // DataOutputStream sends a bounded UTF-8 byte count in network order.
    private static string ReadText(BinaryReader input, int maximum) {
        int length = System.Net.IPAddress.NetworkToHostOrder(input.ReadInt32());
        if (length < 1 || length > maximum) throw new InvalidDataException();
        byte[] bytes = input.ReadBytes(length);
        if (bytes.Length != length) throw new EndOfStreamException();
        return new UTF8Encoding(false, true).GetString(bytes);
    }

    private LockedTray(BinaryReader input) {
        if (input.ReadByte() != 1) throw new InvalidDataException();
        workspace = ReadText(input, 131072);
        eventName = ReadText(input, 128);
        if (!eventName.StartsWith(@"Local\MonicaLockedTray-", StringComparison.Ordinal)) throw new InvalidDataException();
        string tip = ReadText(input, 2048);
        string fill = ReadText(input, 2048);
        string open = ReadText(input, 2048);
        string search = ReadText(input, 2048);
        string lockLabel = ReadText(input, 2048);
        string exit = ReadText(input, 2048);
        for (int i = 0; i < shortcuts.Length; i++) shortcuts[i] = input.ReadByte();
        // Installed at app/resources/tray. Never accept an executable from the pipe.
        launcher = Path.GetFullPath(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, @"..\..\..\Monica KMP.exe"));
        if (!File.Exists(launcher) || !Path.IsPathRooted(workspace)) throw new InvalidDataException();
        CreateHandle(new CreateParams { Parent = new IntPtr(-3) });
        menu.MenuItems.Add(fill, Wake);
        menu.MenuItems.Add(open, Wake);
        menu.MenuItems.Add(search, Wake);
        menu.MenuItems.Add("-");
        menu.MenuItems.Add(new MenuItem(lockLabel) { Enabled = false });
        menu.MenuItems.Add(exit, delegate { Application.ExitThread(); });
        icon.Text = tip.Length > 63 ? tip.Substring(0, 63) : tip;
        icon.Icon = Icon.ExtractAssociatedIcon(launcher);
        if (icon.Icon == null) throw new InvalidDataException();
        icon.ContextMenu = menu;
        icon.DoubleClick += Wake;
        icon.Visible = true;
    }

    private void Wake(object sender, EventArgs args) {
        // Keep the icon and lock if the launcher fails before reaching the desktop entry point.
        if (launching != null && !launching.HasExited) return;
        if (launching != null) launching.Dispose();
        launching = null;
        try {
            launching = Process.Start(new ProcessStartInfo(launcher) {
                UseShellExecute = false, WorkingDirectory = Path.GetDirectoryName(launcher)
            });
        } catch (System.ComponentModel.Win32Exception) { }
    }

    protected override void WndProc(ref Message message) {
        if (message.Msg == Retire) Application.ExitThread();
        else if (message.Msg == HotKey) {
            long id = message.WParam.ToInt64();
            if (id != 1 && id != 3) return;
            int offset = (int)id - 1;
            long keys = message.LParam.ToInt64();
            if (shortcuts[offset] != 0 && (keys & 15) == shortcuts[offset] &&
                (keys >> 16) == shortcuts[offset + 1]) Wake(this, EventArgs.Empty);
        }
        else base.WndProc(ref message);
    }

    private void Run(FileStream instance, EventWaitHandle retire) {
        var timer = Stopwatch.StartNew();
        while (true) {
            if (retire.WaitOne(0)) return;
            try { instance.Lock(0, long.MaxValue); break; }
            catch (IOException) {
                if (timer.ElapsedMilliseconds >= 10000) return;
                Thread.Sleep(40);
            }
        }
        IntPtr window = Handle;
        var wait = ThreadPool.RegisterWaitForSingleObject(retire, delegate {
            PostMessage(window, Retire, IntPtr.Zero, IntPtr.Zero);
        }, null, Timeout.Infinite, true);
        try {
            for (int i = 0; i < shortcuts.Length; i += 2) {
                if (shortcuts[i] == 0) continue;
                // The old JVM's hotkey thread may still be releasing its registration.
                for (int attempt = 0; attempt < 10; attempt++) {
                    if (RegisterHotKey(window, i + 1, shortcuts[i] | NoRepeat, shortcuts[i + 1])) break;
                    if (retire.WaitOne(40)) return;
                }
            }
            // A show request may have reached the retiring JVM just after its commit.
            if (File.Exists(Path.Combine(workspace, ".show-main-window"))) Wake(this, EventArgs.Empty);
            Application.Run();
        } finally {
            retire.Set();
            wait.Unregister(null);
            UnregisterHotKey(window, 1);
            UnregisterHotKey(window, 3);
        }
    }

    public void Dispose() {
        icon.Visible = false;
        icon.Dispose();
        menu.Dispose();
        if (launching != null) launching.Dispose();
        DestroyHandle();
    }

    private FileStream OpenInstanceFile() {
        string path = Path.Combine(workspace, ".instance.lock");
        if ((File.GetAttributes(path) & (FileAttributes.Directory | FileAttributes.ReparsePoint)) != 0)
            throw new InvalidDataException();
        return new FileStream(path, FileMode.Open, FileAccess.Write, FileShare.ReadWrite);
    }

    [STAThread]
    private static int Main() {
        try {
            using (var timeout = new System.Threading.Timer(delegate { Environment.Exit(1); }, null, 15000, Timeout.Infinite))
            using (var input = new BinaryReader(Console.OpenStandardInput()))
            using (var tray = new LockedTray(input))
            using (var file = tray.OpenInstanceFile()) {
                bool created;
                using (var retire = new EventWaitHandle(false, EventResetMode.ManualReset, tray.eventName, out created)) {
                    if (!created) return 1;
                    Stream output = Console.OpenStandardOutput();
                    output.WriteByte(1);
                    output.Flush();
                    if (input.ReadByte() != 2) return 1;
                    timeout.Change(Timeout.Infinite, Timeout.Infinite);
                    tray.Run(file, retire);
                }
            }
            return 0;
        } catch (Exception) { return 1; }
    }
}

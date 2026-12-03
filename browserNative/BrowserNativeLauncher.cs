using System;
using System.Diagnostics;
using System.IO;
using System.Threading.Tasks;

// Windows console native host. The packaged GUI launcher does not provide stdio.
internal static class BrowserNativeLauncher {
    private const string Origin = "chrome-extension://ocblbekhljjegadaehklnpblapjnpeho/";
    private static string Quote(string value) { return "\"" + value.Replace("\\", "\\").Replace("\"", "\\\"") + "\""; }
    private static void Forward(Stream input, Stream output) {
        byte[] buffer = new byte[8192];
        try {
            int count;
            while ((count = input.Read(buffer, 0, buffer.Length)) > 0) {
                output.Write(buffer, 0, count);
                // Process pipe streams may buffer small writes. A cancel must reach
                // the host while it is waiting for confirmation, without another frame.
                output.Flush();
                Array.Clear(buffer, 0, count);
            }
        } finally { Array.Clear(buffer, 0, buffer.Length); }
    }
    private static int Main(string[] args) {
        if (args.Length < 1 || args[0] != Origin) return 2;
        try {
            DirectoryInfo root = new DirectoryInfo(AppDomain.CurrentDomain.BaseDirectory);
            for (int i = 0; i < 5 && root != null; i++, root = root.Parent) {
                string java = Path.Combine(root.FullName, "runtime", "bin", "java.exe");
                string jars = Path.Combine(root.FullName, "app");
                if (!File.Exists(java) || !Directory.Exists(jars) || Directory.GetFiles(jars, "*.jar").Length == 0) continue;
                // This process only forwards bounded native messages; it never opens a vault or runs a KDF.
                var start = new ProcessStartInfo(java, "-Xms16m -Xmx256m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC --enable-native-access=ALL-UNNAMED -cp " + Quote(Path.Combine(jars, "*")) + " com.monicapass.kmp.browser.BrowserNativeHostMainKt " + Origin) {
                    UseShellExecute = false, CreateNoWindow = true,
                    RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true
                };
                using (var child = Process.Start(start)) {
                    if (child == null) return 3;
                    Task.Run(() => { try { Forward(Console.OpenStandardInput(), child.StandardInput.BaseStream); } catch { }
                        finally { try { child.StandardInput.Close(); } catch { } } });
                    // Diagnostics are deliberately discarded; stdout contains framed messages only.
                    Task.Run(async () => { try { await child.StandardError.BaseStream.CopyToAsync(Stream.Null); } catch { } });
                    Forward(child.StandardOutput.BaseStream, Console.OpenStandardOutput());
                    child.WaitForExit(); return child.ExitCode;
                }
            }
        } catch { }
        return 3;
    }
}

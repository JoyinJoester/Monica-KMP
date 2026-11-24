# Static Win32 UserConsentVerifier bridge. No credential bytes enter this process.
$ErrorActionPreference = 'Stop'
[Console]::InputEncoding = [Text.UTF8Encoding]::new($false)
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
$request = [Console]::ReadLine() | ConvertFrom-Json
if ($request.operation -notin @('check', 'verify') -or
    [string]$request.id -notmatch '^[0-9a-f-]{36}$' -or
    ([string]$request.reason).Length -gt 256) { exit 2 }

Add-Type -TypeDefinition @'
using System;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Threading;

public static class MonicaHelloWin32 {
    [DllImport("combase.dll")] static extern int RoInitialize(uint mode);
    [DllImport("combase.dll")] static extern void RoUninitialize();
    [DllImport("combase.dll", CharSet=CharSet.Unicode)] static extern int WindowsCreateString(string text, uint length, out IntPtr value);
    [DllImport("combase.dll")] static extern int WindowsDeleteString(IntPtr value);
    [DllImport("combase.dll")] static extern int RoGetActivationFactory(IntPtr name, ref Guid iid, out IntPtr factory);
    [DllImport("user32.dll")] static extern bool IsWindow(IntPtr window);
    [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr window);
    [DllImport("user32.dll")] static extern bool IsIconic(IntPtr window);
    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr window, out uint pid);

    [UnmanagedFunctionPointer(CallingConvention.StdCall)] delegate int Query(IntPtr self, ref Guid iid, out IntPtr result);
    [UnmanagedFunctionPointer(CallingConvention.StdCall)] delegate uint Release(IntPtr self);
    [UnmanagedFunctionPointer(CallingConvention.StdCall)] delegate int AsyncCall(IntPtr self, out IntPtr operation);
    [UnmanagedFunctionPointer(CallingConvention.StdCall)] delegate int VerifyCall(IntPtr self, IntPtr window, IntPtr message, ref Guid iid, out IntPtr operation);
    [UnmanagedFunctionPointer(CallingConvention.StdCall)] delegate int IntCall(IntPtr self, out int value);
    [UnmanagedFunctionPointer(CallingConvention.StdCall)] delegate int VoidCall(IntPtr self);

    static T Slot<T>(IntPtr self, int slot) {
        if (self == IntPtr.Zero) throw new InvalidOperationException();
        IntPtr table = Marshal.ReadIntPtr(self);
        return (T)(object)Marshal.GetDelegateForFunctionPointer(Marshal.ReadIntPtr(table, slot * IntPtr.Size), typeof(T));
    }
    static void Check(int result) { if (result < 0) Marshal.ThrowExceptionForHR(result); }
    static IntPtr StringHandle(string text) {
        IntPtr value; Check(WindowsCreateString(text, (uint)text.Length, out value)); return value;
    }
    static void ReleaseObject(IntPtr value) { if (value != IntPtr.Zero) Slot<Release>(value, 2)(value); }
    static IntPtr Factory(IntPtr name, string iidText) {
        Guid iid = new Guid(iidText); IntPtr value;
        Check(RoGetActivationFactory(name, ref iid, out value)); return value;
    }
    static bool OwnerCurrent(IntPtr window, uint pid, bool requireForeground) {
        if (window == IntPtr.Zero || pid == 0 || !IsWindow(window) || !IsWindowVisible(window) || IsIconic(window)) return false;
        uint actual; GetWindowThreadProcessId(window, out actual);
        if (actual != pid) return false;
        if (requireForeground) { GetWindowThreadProcessId(GetForegroundWindow(), out actual); if (actual != pid) return false; }
        return true;
    }
    static int AwaitResult(IntPtr operation, int deadlineMs, Func<bool> ownerValid = null) {
        IntPtr info = IntPtr.Zero; bool finished = false;
        try {
            Guid iid = new Guid("00000036-0000-0000-C000-000000000046");
            Check(Slot<Query>(operation, 0)(operation, ref iid, out info));
            var clock = Stopwatch.StartNew();
            while (clock.ElapsedMilliseconds < deadlineMs) {
                if (ownerValid != null && !ownerValid()) throw new InvalidOperationException();
                int status; Check(Slot<IntCall>(info, 7)(info, out status));
                if (status == 1) {
                    int result; Check(Slot<IntCall>(operation, 8)(operation, out result)); finished = true; return result;
                }
                if (status != 0) throw new InvalidOperationException();
                Thread.Sleep(20);
            }
            throw new TimeoutException();
        } finally {
            if (info != IntPtr.Zero) {
                if (!finished) { try { Slot<VoidCall>(info, 9)(info); } catch {} }
                try { Slot<VoidCall>(info, 10)(info); } catch {}
                ReleaseObject(info);
            }
        }
    }
    public static string Run(string mode, long hwnd, uint pid, string reason) {
        IntPtr name = IntPtr.Zero, factory = IntPtr.Zero, operation = IntPtr.Zero, message = IntPtr.Zero;
        bool initialized = false;
        try {
            Check(RoInitialize(1)); initialized = true;
            name = StringHandle("Windows.Security.Credentials.UI.UserConsentVerifier");
            // Query the desktop-only interface during the non-prompting capability check too.
            factory = Factory(name, "39E050C3-4E74-441A-8DC0-B81104DF949C");
            if (mode == "check") {
                ReleaseObject(factory); factory = IntPtr.Zero;
                factory = Factory(name, "AF4F3F91-564C-4DDC-B8B5-973447627C65");
                Check(Slot<AsyncCall>(factory, 6)(factory, out operation));
                int available = AwaitResult(operation, 6000);
                string[] statuses = { "Available", "DeviceNotPresent", "NotConfiguredForUser", "DisabledByPolicy", "DeviceBusy" };
                return available >= 0 && available < statuses.Length ? statuses[available] : "Unavailable";
            }
            IntPtr owner = new IntPtr(hwnd);
            if (!OwnerCurrent(owner, pid, true)) return "InvalidOwner";
            message = StringHandle(reason);
            Guid operationId = new Guid("fd596ffd-2318-558f-9dbe-d21df43764a5");
            // IUserConsentVerifierInterop inherits IInspectable: its method is slot 6.
            Check(Slot<VerifyCall>(factory, 6)(factory, owner, message, ref operationId, out operation));
            int verified = AwaitResult(operation, 90000, () => OwnerCurrent(owner, pid, false));
            if (verified != 0) return "Canceled";
            // The system prompt may own focus while waiting. After completion, require
            // Windows to have returned to this app; never activate it on the user's behalf.
            var restore = Stopwatch.StartNew();
            while (restore.ElapsedMilliseconds < 1000) {
                if (OwnerCurrent(owner, pid, true)) return "Verified";
                Thread.Sleep(20);
            }
            return "InvalidOwner";
        } catch { return "Unavailable"; }
        finally {
            ReleaseObject(operation); ReleaseObject(factory);
            if (message != IntPtr.Zero) WindowsDeleteString(message);
            if (name != IntPtr.Zero) WindowsDeleteString(name);
            if (initialized) RoUninitialize();
        }
    }
}
'@

$status = [MonicaHelloWin32]::Run([string]$request.operation, [long]$request.hwnd, [uint32]$request.pid, [string]$request.reason)
[Console]::WriteLine((@{ id = [string]$request.id; status = $status } | ConvertTo-Json -Compress))

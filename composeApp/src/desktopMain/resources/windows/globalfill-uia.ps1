$ErrorActionPreference = 'Stop'
[Console]::InputEncoding = [Text.UTF8Encoding]::new($false)
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
$script:written = 0
$script:characters = 0
$script:keyboard = $false
$script:attempted = $false
function Emit($value) { [Console]::WriteLine(($value | ConvertTo-Json -Compress -Depth 10)); [Console]::Out.Flush() }
function Fail([string]$code) { throw [InvalidOperationException]::new($code) }
# STANDARD_PROVIDER_REGISTRATION_BEGIN
function InitializeStandardProviders([scriptblock]$register) {
    try { & $register }
    catch {
        # Windows PowerShell/.NET Framework can fail the first standard proxy
        # registration with NRE. Retry only this initialization, once, before
        # reading a target or receiving credentials. A second failure escapes.
        if ($_.Exception.GetBaseException() -isnot [NullReferenceException]) { throw }
        & $register
    }
}
# STANDARD_PROVIDER_REGISTRATION_END
try {
    Add-Type -AssemblyName UIAutomationClient
    Add-Type -AssemblyName UIAutomationTypes
    Add-Type -AssemblyName UIAutomationClientsideProviders
    $standardIdentity = 'UIAutomationClientsideProviders, Version=4.0.0.0, Culture=neutral, PublicKeyToken=31bf3856ad364e35'
    $standardAssembly = [AppDomain]::CurrentDomain.GetAssemblies() | Where-Object { $_.FullName -ceq $standardIdentity } | Select-Object -First 1
    if ($null -eq $standardAssembly) { Fail 'unsupported' }
    $standardType = $standardAssembly.GetType('UIAutomationClientsideProviders.UIAutomationClientSideProviders',$true,$false)
    $standardField = $standardType.GetField('ClientSideProviderDescriptionTable',[Reflection.BindingFlags]'Static,Public')
    if ($null -eq $standardField -or $standardField.FieldType -ne [Windows.Automation.ClientSideProviderDescription[]]) { Fail 'unsupported' }
    $standardTable = [Windows.Automation.ClientSideProviderDescription[]]$standardField.GetValue($null)
    InitializeStandardProviders { [Windows.Automation.ClientSettings]::RegisterClientSideProviders($standardTable) }
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Security.Principal;
public static class MonicaFillNative {
    [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr window, out uint pid);
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr window);
    [DllImport("user32.dll")] public static extern bool IsWindow(IntPtr window);
    [DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr window);
    [DllImport("user32.dll")] public static extern bool IsIconic(IntPtr window);
    [DllImport("user32.dll")] public static extern IntPtr GetAncestor(IntPtr window, uint flags);
    [DllImport("user32.dll")] private static extern bool GetGUIThreadInfo(uint thread, ref GUI info);
    [DllImport("user32.dll")] private static extern short GetAsyncKeyState(int key);
    [DllImport("user32.dll")] private static extern uint SendInput(uint count, INPUT[] inputs, int size);
    [DllImport("kernel32.dll")] private static extern IntPtr OpenProcess(uint rights, bool inherit, uint pid);
    [DllImport("kernel32.dll")] private static extern bool CloseHandle(IntPtr handle);
    [DllImport("advapi32.dll")] private static extern bool OpenProcessToken(IntPtr process, uint rights, out IntPtr token);
    [DllImport("advapi32.dll")] private static extern bool GetTokenInformation(IntPtr token, int kind, IntPtr info, uint size, out uint required);
    [DllImport("advapi32.dll")] private static extern IntPtr GetSidSubAuthorityCount(IntPtr sid);
    [DllImport("advapi32.dll")] private static extern IntPtr GetSidSubAuthority(IntPtr sid, uint index);
    [StructLayout(LayoutKind.Sequential)] private struct GUI { public uint cbSize, flags; public IntPtr active, focus, capture, menu, move, caret; public int left, top, right, bottom; }
    [StructLayout(LayoutKind.Sequential)] private struct KEYBOARD { public ushort vk, scan; public uint flags, time; public UIntPtr extra; }
    [StructLayout(LayoutKind.Sequential)] private struct MOUSE { public int dx, dy; public uint data, flags, time; public UIntPtr extra; }
    [StructLayout(LayoutKind.Explicit)] private struct UNION { [FieldOffset(0)] public KEYBOARD keyboard; [FieldOffset(0)] public MOUSE mouse; }
    [StructLayout(LayoutKind.Sequential)] private struct INPUT { public uint type; public UNION union; }
    public static uint Pid(IntPtr hwnd) { uint pid; GetWindowThreadProcessId(hwnd, out pid); return pid; }
    public static IntPtr Focus(IntPtr hwnd) {
        uint pid; uint thread = GetWindowThreadProcessId(hwnd, out pid);
        GUI info = new GUI(); info.cbSize = (uint)Marshal.SizeOf(typeof(GUI));
        return thread != 0 && GetGUIThreadInfo(thread, ref info) ? info.focus : IntPtr.Zero;
    }
    private static uint Integrity(IntPtr token) {
        uint size; GetTokenInformation(token, 25, IntPtr.Zero, 0, out size);
        if (size == 0 || size > 65536) throw new InvalidOperationException();
        IntPtr memory = Marshal.AllocHGlobal((int)size);
        try {
            if (!GetTokenInformation(token, 25, memory, size, out size)) throw new InvalidOperationException();
            IntPtr sid = Marshal.ReadIntPtr(memory);
            byte count = Marshal.ReadByte(GetSidSubAuthorityCount(sid));
            if (count == 0) throw new InvalidOperationException();
            return unchecked((uint)Marshal.ReadInt32(GetSidSubAuthority(sid, (uint)(count - 1))));
        } finally { Marshal.FreeHGlobal(memory); }
    }
    public static bool SameUserAndIntegrity(uint pid) {
        IntPtr process = OpenProcess(0x1000, false, pid), target = IntPtr.Zero;
        if (process == IntPtr.Zero) return false;
        try {
            if (!OpenProcessToken(process, 8, out target)) return false;
            using (WindowsIdentity caller = WindowsIdentity.GetCurrent())
            using (WindowsIdentity other = new WindowsIdentity(target)) {
                return caller.User != null && caller.User.Equals(other.User) && Integrity(caller.Token) == Integrity(target);
            }
        } catch { return false; }
        finally { if (target != IntPtr.Zero) CloseHandle(target); CloseHandle(process); }
    }
    public static bool ModifiersClear() {
        foreach (int key in new int[] { 0x10, 0x11, 0x12, 0x5B, 0x5C }) if ((GetAsyncKeyState(key) & 0x8000) != 0) return false;
        return true;
    }
    private static INPUT Key(ushort vk, ushort scan, uint flags) {
        INPUT item = new INPUT(); item.type = 1;
        item.union.keyboard = new KEYBOARD { vk = vk, scan = scan, flags = flags };
        return item;
    }
    public static bool NavigationKey(ushort vk) {
        if ((vk != 9 && vk != 13) || !ModifiersClear()) return false;
        INPUT[] pair = new INPUT[] { Key(vk,0,0), Key(vk,0,2) };
        uint sent = SendInput(2, pair, Marshal.SizeOf(typeof(INPUT)));
        if (sent == 1) SendInput(1, new INPUT[] { pair[1] }, Marshal.SizeOf(typeof(INPUT)));
        return sent == 2;
    }
    public static uint SelectAll() {
        INPUT[] items = new INPUT[] { Key(0x11,0,0), Key(0x41,0,0), Key(0x41,0,2), Key(0x11,0,2) };
        uint sent = SendInput((uint)items.Length, items, Marshal.SizeOf(typeof(INPUT)));
        if (sent > 0 && sent < 4) {
            // Release only keys whose synthetic down event was accepted. These are
            // non-secret key-up events; cleanup itself can still fail under UIPI.
            INPUT[] cleanup = sent == 2 ? new INPUT[] { Key(0x41,0,2), Key(0x11,0,2) } : new INPUT[] { Key(0x11,0,2) };
            SendInput((uint)cleanup.Length, cleanup, Marshal.SizeOf(typeof(INPUT)));
        }
        return sent;
    }
    public static uint Unicode(string value) {
        INPUT[] items = new INPUT[value.Length * 2];
        for (int i = 0; i < value.Length; i++) { items[i*2] = Key(0,value[i],4); items[i*2+1] = Key(0,value[i],6); }
        return SendInput((uint)items.Length, items, Marshal.SizeOf(typeof(INPUT)));
    }
}
'@
    function Id($element) { return ,([int[]]$element.GetRuntimeId()) }
    function SameId($left, $right) {
        if ($null -eq $left -or $null -eq $right -or $left.Count -ne $right.Count) { return $false }
        for ($index = 0; $index -lt $left.Count; $index++) { if ([long]$left[$index] -ne [long]$right[$index]) { return $false } }
        return $true
    }
    function CanValue($element) {
        if (!$element.Current.IsEnabled -or $element.Current.IsOffscreen -or $element.Current.ControlType -ne [Windows.Automation.ControlType]::Edit) { return $false }
        $pattern = $null
        return $element.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$pattern) -and !$pattern.Current.IsReadOnly
    }
    function CanKeyboard($element) {
        if (!$element.Current.IsEnabled -or $element.Current.IsOffscreen -or !$element.Current.IsKeyboardFocusable -or
            !$element.Current.HasKeyboardFocus -or $element.Current.ControlType -ne [Windows.Automation.ControlType]::Edit) { return $false }
        $pattern = $null
        if ($element.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$pattern) -and $pattern.Current.IsReadOnly) { return $false }
        return $true
    }
    function UnderRoot($element, $root) {
        $rootId = Id $root
        for ($index = 0; $index -lt 64 -and $null -ne $element; $index++) {
            if (SameId (Id $element) $rootId) { return $true }
            $element = [Windows.Automation.TreeWalker]::ControlViewWalker.GetParent($element)
        }
        return $false
    }
    function FindControl($root, $runtimeId, [int]$pidValue) {
        $condition = [Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::ProcessIdProperty, $pidValue)
        $controls = $root.FindAll([Windows.Automation.TreeScope]::Subtree, $condition)
        if ($controls.Count -gt 10000) { Fail 'unsupported' }
        for ($index = 0; $index -lt $controls.Count; $index++) {
            $candidate = $controls.Item($index)
            if (SameId (Id $candidate) $runtimeId) { return $candidate }
        }
        Fail 'stale'
    }
    function LoginPair($focused, $root, [int]$pidValue) {
        $ancestor = [Windows.Automation.TreeWalker]::ControlViewWalker.GetParent($focused)
        for ($level = 0; $level -lt 8 -and $null -ne $ancestor; $level++) {
            $condition = [Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::ControlTypeProperty, [Windows.Automation.ControlType]::Edit)
            $edits = $ancestor.FindAll([Windows.Automation.TreeScope]::Descendants, $condition)
            if ($edits.Count -gt 128) { return $null }
            $writable = @()
            for ($index = 0; $index -lt $edits.Count; $index++) {
                $candidate = $edits.Item($index)
                if ($candidate.Current.ProcessId -eq $pidValue -and (CanValue $candidate)) { $writable += $candidate }
            }
            if ($writable.Count -eq 2) {
                $users = @($writable | Where-Object { !$_.Current.IsPassword })
                $passwords = @($writable | Where-Object { $_.Current.IsPassword })
                if ($users.Count -eq 1 -and $passwords.Count -eq 1 -and
                    $users[0].Current.AutomationId.ToLowerInvariant() -match '(^|textbox|input|field)(username|user|email|login|account|identifierid|loginfmt)(field|input|textbox|text|id)?$' -and
                    ((SameId (Id $focused) (Id $users[0])) -or (SameId (Id $focused) (Id $passwords[0])))) {
                    return @{ form = (Id $ancestor); username = (Id $users[0]); password = (Id $passwords[0]) }
                }
            }
            if (SameId (Id $ancestor) (Id $root)) { return $null }
            $ancestor = [Windows.Automation.TreeWalker]::ControlViewWalker.GetParent($ancestor)
        }
        return $null
    }
    function CheckTarget($target) {
        $handle = [IntPtr]([long]$target.hwnd)
        if (![MonicaFillNative]::IsWindow($handle) -or ![MonicaFillNative]::IsWindowVisible($handle) -or [MonicaFillNative]::IsIconic($handle) -or
            [MonicaFillNative]::Pid($handle) -ne [uint32]$target.pid) { Fail 'stale' }
        $process = [Diagnostics.Process]::GetProcessById([int]$target.pid)
        try { if ($process.StartTime.ToFileTimeUtc().ToString() -ne [string]$target.startedTicks) { Fail 'stale' } }
        finally { $process.Dispose() }
        if (![MonicaFillNative]::SameUserAndIntegrity([uint32]$target.pid)) { Fail 'permission' }
        return $handle
    }
    function ExactFocused($target, $focused) {
        $handle = CheckTarget $target
        if ([MonicaFillNative]::GetForegroundWindow() -ne $handle -or
            !(SameId (Id ([Windows.Automation.AutomationElement]::FocusedElement)) $target.focusId) -or
            !$focused.Current.IsEnabled -or $focused.Current.IsOffscreen -or !$focused.Current.HasKeyboardFocus) { Fail 'stale' }
    }
    $request = [Console]::ReadLine() | ConvertFrom-Json
    if ($request.mode -eq 'capture') {
        $handle = [IntPtr]([long]$request.captureHwnd)
        if ($handle -ne [MonicaFillNative]::GetForegroundWindow()) { Fail 'stale' }
        $pidValue = [MonicaFillNative]::Pid($handle)
        if ($pidValue -ne [uint32]$request.capturePid) { Fail 'stale' }
        if ($handle -eq [IntPtr]::Zero -or $pidValue -eq [uint32]$request.ownPid) { Emit @{ status = 'blocked' }; exit }
        $process = [Diagnostics.Process]::GetProcessById([int]$pidValue)
        try { $processName = $process.ProcessName; $startedTicks = $process.StartTime.ToFileTimeUtc().ToString() }
        finally { $process.Dispose() }
        if ($startedTicks -ne [string]$request.captureStartedTicks) { Fail 'stale' }
        if ($processName.ToLowerInvariant() -in @('explorer','dwm','sihost','shellexperiencehost','startmenuexperiencehost','searchhost','searchapp','lockapp','logonui','applicationframehost')) { Emit @{ status = 'blocked' }; exit }
        if (![MonicaFillNative]::SameUserAndIntegrity($pidValue)) { Fail 'permission' }
        $root = [Windows.Automation.AutomationElement]::FromHandle($handle)
        $focused = [Windows.Automation.AutomationElement]::FocusedElement
        if ($null -eq $focused -or $focused.Current.ProcessId -ne [int]$pidValue -or !(UnderRoot $focused $root) -or
            $focused.Current.ControlType -ne [Windows.Automation.ControlType]::Edit -or !$focused.Current.IsEnabled -or $focused.Current.IsOffscreen) { Fail 'unsupported' }
        $focusId = Id $focused
        if ($focusId.Count -gt 64) { Fail 'unsupported' }
        $nativeFocus = [MonicaFillNative]::Focus($handle)
        if ($nativeFocus.ToInt64().ToString() -ne [string]$request.captureFocusHwnd) { Fail 'stale' }
        $keyboard = $nativeFocus -ne [IntPtr]::Zero -and (CanKeyboard $focused)
        $canValue = CanValue $focused
        $pair = LoginPair $focused $root ([int]$pidValue)
        $target = @{ hwnd = $handle.ToInt64().ToString(); pid = $pidValue; processName = $processName; startedTicks = $startedTicks;
            focusId = $focusId; nativeFocus = $nativeFocus.ToInt64().ToString(); isPassword = $focused.Current.IsPassword;
            canValue = $canValue; canKeyboard = $keyboard; canLogin = $null -ne $pair; pair = $pair }
        if ($root.Current.Name.Length -le 512) { $target.windowTitle = $root.Current.Name }
        [void](CheckTarget $target)
        ExactFocused $target $focused
        if (!$canValue -and !$keyboard) { Fail 'unsupported' }
        Emit @{ status = 'captured'; target = $target }
        exit
    }
    $target = $request.target
    $handle = CheckTarget $target
    $foreground = [MonicaFillNative]::GetForegroundWindow()
    $foregroundPid = [MonicaFillNative]::Pid($foreground)
    if ($foreground -ne $handle -and $foregroundPid -ne [uint32]$request.ownPid) { Fail 'stale' }
    if ($foreground -eq $handle -and
        (!(SameId (Id ([Windows.Automation.AutomationElement]::FocusedElement)) $target.focusId) -or
        [MonicaFillNative]::Focus($handle).ToInt64().ToString() -ne [string]$target.nativeFocus)) { Fail 'stale' }
    if ($foreground -ne $handle -and ![MonicaFillNative]::SetForegroundWindow($handle)) { Fail 'stale' }
    $root = [Windows.Automation.AutomationElement]::FromHandle($handle)
    $focused = FindControl $root $target.focusId ([int]$target.pid)
    $focused.SetFocus()
    ExactFocused $target $focused
    $autoType = $request.mode -eq 'autoType'
    if ($autoType) {
        $steps = @($request.steps)
        $keys = @($steps | Where-Object { $_ -notmatch '^DELAY [0-9]{1,4}$' }) -join ','
        if ($steps.Count -gt 12 -or $keys -cnotmatch '^(USERNAME(,TAB,PASSWORD)?|PASSWORD)(,ENTER)?$' -or
            [string]::IsNullOrWhiteSpace($target.windowTitle) -or $root.Current.Name -cne $target.windowTitle -or
            !(CanValue $focused) -or $focused.Current.IsPassword -ne $keys.StartsWith('PASSWORD')) { Fail 'unsupported' }
        $wait = 0
        foreach ($step in $steps) {
            if ($step -cmatch '^DELAY ([0-9]{1,4})$') { $wait += [int]$Matches[1] }
            elseif ($step -cnotin @('USERNAME','PASSWORD','TAB','ENTER')) { Fail 'unsupported' }
        }
        if ($wait -gt 1500) { Fail 'unsupported' }
    }
    if ($request.mode -eq 'login' -or ($autoType -and $steps -contains 'TAB')) {
        if (!$target.canLogin -or $null -eq $target.pair) { Fail 'unsupported' }
        $form = FindControl $root $target.pair.form ([int]$target.pid)
        $userField = FindControl $form $target.pair.username ([int]$target.pid)
        $passwordField = FindControl $form $target.pair.password ([int]$target.pid)
        $currentPair = LoginPair $focused $root ([int]$target.pid)
        if ($null -eq $currentPair -or !(SameId $currentPair.form $target.pair.form) -or
            !(SameId $currentPair.username $target.pair.username) -or !(SameId $currentPair.password $target.pair.password) -or
            !(CanValue $userField) -or !(CanValue $passwordField)) { Fail 'unsupported' }
    } elseif (!$autoType -and $request.mode -ne 'focused') { Fail 'unsupported' }
    Emit @{ status = 'ready' }
    $secrets = [Console]::ReadLine() | ConvertFrom-Json
    if ($null -eq $secrets) { Fail 'revoked' }
    ExactFocused $target $focused
    if ($autoType) {
        foreach ($field in @('username','password')) {
            if ($steps -contains $field) {
                $value = [string]$secrets.$field
                if ($value.Length -lt 1 -or $value.Length -gt 4096 -or $value -match '\p{Cc}') { Fail 'unsupported' }
            }
        }
        foreach ($step in $steps) {
            ExactFocused $target $focused
            if ($root.Current.Name -cne $target.windowTitle -or ![MonicaFillNative]::ModifiersClear()) { Fail 'stale' }
            if ($step -cmatch '^DELAY ([0-9]{1,4})$') {
                Start-Sleep -Milliseconds ([int]$Matches[1])
            } elseif ($step -eq 'TAB') {
                if (![MonicaFillNative]::NavigationKey(9)) { Fail 'partial' }
                # Never send a password to an arbitrary control reached by Tab.
                $focused = $passwordField
                $target.focusId = $target.pair.password
                for ($i = 0; $i -lt 25 -and !$focused.Current.HasKeyboardFocus; $i++) { Start-Sleep -Milliseconds 10 }
                ExactFocused $target $focused
            } elseif ($step -eq 'ENTER') {
                if (![MonicaFillNative]::NavigationKey(13)) { Fail 'partial' }
            } else {
                $pattern = $null
                if ($focused.Current.IsPassword -ne ($step -eq 'PASSWORD') -or !(CanValue $focused) -or
                    !$focused.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$pattern)) { Fail 'stale' }
                ExactFocused $target $focused
                $script:attempted = $true
                $pattern.SetValue([string]$secrets.$step)
                $script:written++
            }
        }
    } elseif ($request.mode -eq 'login') {
        $userText = [string]$secrets.username
        $passwordText = [string]$secrets.password
        if ($userText.Length -gt 4096 -or $passwordText.Length -gt 4096 -or $userText.Contains([char]0) -or $passwordText.Contains([char]0)) { Fail 'unsupported' }
        $pattern = $null
        if (!(CanValue $userField) -or !$userField.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$pattern)) { Fail 'unsupported' }
        ExactFocused $target $focused
        $script:attempted = $true
        $pattern.SetValue($userText)
        $script:written = 1
        ExactFocused $target $focused
        $pattern = $null
        if (!(CanValue $passwordField) -or !$passwordField.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$pattern)) { Fail 'unsupported' }
        $script:attempted = $true
        $pattern.SetValue($passwordText)
        $script:written = 2
    } else {
        $text = [string]$secrets.text
        if ($text.Length -gt 4096 -or $text.Contains([char]0)) { Fail 'unsupported' }
        $pattern = $null
        if ((CanValue $focused) -and $focused.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern, [ref]$pattern)) {
            ExactFocused $target $focused
            $script:attempted = $true
            $pattern.SetValue($text)
            $script:written = 1
        } else {
            if (!$request.allowKeyboard -or !$target.canKeyboard -or !(CanKeyboard $focused) -or ![MonicaFillNative]::ModifiersClear()) { Fail 'unsupported' }
            foreach ($character in $text.ToCharArray()) { if ([char]::IsControl($character)) { Fail 'unsupported' } }
            function KeyboardFocus() {
                ExactFocused $target $focused
                if (!(CanKeyboard $focused) -or [MonicaFillNative]::Focus($handle).ToInt64().ToString() -ne [string]$target.nativeFocus) { Fail 'stale' }
            }
            KeyboardFocus
            $script:keyboard = $true
            $script:attempted = $true
            if ([MonicaFillNative]::SelectAll() -ne 4) { Fail 'partial' }
            $offset = 0
            while ($offset -lt $text.Length) {
                KeyboardFocus
                if (![MonicaFillNative]::ModifiersClear()) { Fail 'partial' }
                $count = [Math]::Min(16, $text.Length - $offset)
                if ($count -gt 1 -and [char]::IsHighSurrogate($text[$offset + $count - 1])) { $count-- }
                $sent = [MonicaFillNative]::Unicode($text.Substring($offset, $count))
                $script:characters += [int][Math]::Floor($sent / 2)
                if ($sent -ne $count * 2) { Fail 'partial' }
                $offset += $count
                KeyboardFocus
            }
            $script:written = 1
        }
    }
    Emit @{ status = 'filled'; fieldsWritten = $script:written; usedKeyboard = $script:keyboard; charactersWritten = $script:characters; attempted = $script:attempted }
} catch {
    $code = $_.Exception.Message
    if ($code -notin @('unsupported','stale','permission','revoked','partial')) { $code = 'unsupported' }
    if ($script:attempted) { $code = 'partial' }
    Emit @{ status = $code; fieldsWritten = $script:written; usedKeyboard = $script:keyboard; charactersWritten = $script:characters; attempted = $script:attempted }
} finally { $secrets = $null; $text = $null; $userText = $null; $passwordText = $null }

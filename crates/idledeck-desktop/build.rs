//! Embeds the IdleDeck .ico app icon and PerMonitorV2 HiDPI manifest into IdleDeck.exe on Windows.

fn main() {
    println!("cargo::rustc-check-cfg=cfg(bundled_scrcpy)");
    println!("cargo:rerun-if-changed=assets/idledeck.ico");
    println!("cargo:rerun-if-changed=assets/idledeck.manifest");
    println!("cargo:rerun-if-changed=assets/scrcpy-win64.zip");

    if std::path::Path::new("assets/scrcpy-win64.zip").exists() {
        println!("cargo:rustc-cfg=bundled_scrcpy");
    }

    #[cfg(target_os = "windows")]
    {
        let mut res = winresource::WindowsResource::new();
        res.set_icon("assets/idledeck.ico");
        res.set_manifest_file("assets/idledeck.manifest");
        res.set("ProductName", "IdleDeck Desktop");
        res.set("FileDescription", "IdleDeck Multi-Slot Controller (Native Rust)");
        res.set("CompanyName", "IdleDeck");
        if let Err(e) = res.compile() {
            panic!("Failed to compile Windows icon/manifest resource: {e}");
        }
    }
}

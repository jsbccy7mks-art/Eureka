// Usage: axon-harness headless|window <folder with libmpv> [seconds]
#[path = "../../../src-tauri/src/player.rs"]
#[allow(dead_code)]
mod player;
#[path = "../../../src-tauri/src/embed.rs"]
#[allow(dead_code)]
mod embed;

use std::path::Path;

fn main() {
    let a: Vec<String> = std::env::args().collect();
    if a.len() < 3 {
        eprintln!("usage: axon-harness headless|window <folder> [seconds]");
        std::process::exit(2);
    }
    let dir = Path::new(&a[2]);
    let secs: u64 = a.get(3).and_then(|s| s.parse().ok()).unwrap_or(8);
    let url = "av://lavfi:testsrc=duration=3:size=640x360:rate=24";
    let r = match a[1].as_str() {
        "headless" => embed::testkit::play_headless(dir, url, secs),
        "window" => embed::testkit::play_in_window(dir, url, secs),
        _ => Err("headless or window".to_string()),
    };
    match r {
        Ok(notes) => {
            for n in &notes {
                println!("{}", n);
            }
            let bad = notes.iter().any(|n| n.contains("MISSING") || n.contains("NO PICTURE") || n == "loaded 0" || n == "eof 0" || n == "positions 0");
            if bad {
                println!("FAILED");
                std::process::exit(1);
            }
            println!("OK");
        }
        Err(e) => {
            println!("FAILED: {}", e);
            std::process::exit(1);
        }
    }
}

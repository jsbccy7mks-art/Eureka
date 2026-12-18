// Usage: axon-harness headless|window <folder with libmpv>
// (The same test the finished app runs on itself with --axon-self-test; see embed.rs, testkit.)
#[path = "../../../src-tauri/src/player.rs"]
#[allow(dead_code)]
mod player;
#[path = "../../../src-tauri/src/embed.rs"]
#[allow(dead_code)]
mod embed;

fn main() {
    let a: Vec<String> = std::env::args().skip(1).collect();
    if a.len() < 2 {
        eprintln!("usage: axon-harness headless|window <folder>");
        std::process::exit(2);
    }
    std::process::exit(embed::testkit::self_test(&a));
}

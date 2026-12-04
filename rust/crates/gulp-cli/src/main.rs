//! Native desktop CLI sharing the Gulp Rust core crates.

use clap::Parser;

#[derive(Debug, Parser)]
#[command(name = "gulp", version, about = "Gulp offline utilities CLI")]
struct Cli {}

fn main() {
    let _ = Cli::parse();
}

//! Private framed stdin/stdout bridge. No session material in arguments or logs.
use monica_lan_sync::{request_json, MAX_REQUEST_BYTES};
use std::io::{self, Read, Write};
use zeroize::Zeroizing;

fn main() -> io::Result<()> {
    let mut input = io::stdin().lock();
    let mut output = io::stdout().lock();
    let mut header = [0; 4];
    while input.read_exact(&mut header).is_ok() {
        let size = u32::from_be_bytes(header) as usize;
        if !(1..=MAX_REQUEST_BYTES).contains(&size) {
            break;
        }
        let mut bytes = Zeroizing::new(vec![0; size]);
        input.read_exact(&mut bytes)?;
        let Ok(request) = std::str::from_utf8(&bytes) else { break };
        let response = Zeroizing::new(request_json(request));
        output.write_all(&(response.len() as u32).to_be_bytes())?;
        output.write_all(response.as_bytes())?;
        output.flush()?;
    }
    Ok(())
}

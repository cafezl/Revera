/// Extracts the FLAC STREAMINFO block from an ISOBMFF init segment's `dfLa` box.
pub fn extract_stream_info(init: &[u8]) -> Option<Vec<u8>> {
    let k = init.windows(4).position(|w| w == b"dfLa")?;
    let hdr_end = k.checked_add(12)?;
    if hdr_end > init.len() {
        return None;
    }
    let len = ((init[k + 9] as usize) << 16)
        | ((init[k + 10] as usize) << 8)
        | (init[k + 11] as usize);
    if len == 0 {
        return None;
    }
    let end = hdr_end.checked_add(len)?;
    init.get(hdr_end..end).map(|s| s.to_vec())
}

/// Concatenates every `mdat` box payload from a fragmented MP4 segment using
/// overflow-safe bounds checks for both 32-bit and 64-bit (`size == 1`) boxes.
pub fn extract_mdat_payloads(seg: &[u8]) -> Vec<u8> {
    let mut out = Vec::new();
    let mut i = 0usize;
    while i + 8 <= seg.len() {
        let size32 = u32::from_be_bytes([seg[i], seg[i + 1], seg[i + 2], seg[i + 3]]) as u64;
        let (size, hdr): (u64, usize) = if size32 == 1 {
            if i + 16 > seg.len() {
                break;
            }
            let s64 = u64::from_be_bytes([
                seg[i + 8],
                seg[i + 9],
                seg[i + 10],
                seg[i + 11],
                seg[i + 12],
                seg[i + 13],
                seg[i + 14],
                seg[i + 15],
            ]);
            (s64, 16)
        } else if size32 == 0 {
            ((seg.len() - i) as u64, 8)
        } else {
            (size32, 8)
        };

        let remaining = (seg.len() - i) as u64;
        if size < (hdr as u64) || size > remaining {
            break;
        }
        let box_len = size as usize;
        if &seg[i + 4..i + 8] == b"mdat" {
            out.extend_from_slice(&seg[i + hdr..i + box_len]);
        }
        i += box_len;
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_dfla_stream_info() {
        let mut init = vec![0u8; 20];
        init[4..8].copy_from_slice(b"dfLa");
        // FullBox (4 bytes) + metadata block header (4 bytes): length = 4
        init[15] = 4;
        init[16..20].copy_from_slice(&[1, 2, 3, 4]);
        assert_eq!(extract_stream_info(&init), Some(vec![1, 2, 3, 4]));
    }

    #[test]
    fn extracts_mdat_and_ignores_overflowing_64bit_boxes() {
        let mut seg = Vec::new();
        // Valid mdat box: size=12, payload=[0xAA, 0xBB, 0xCC, 0xDD]
        seg.extend_from_slice(&12u32.to_be_bytes());
        seg.extend_from_slice(b"mdat");
        seg.extend_from_slice(&[0xAA, 0xBB, 0xCC, 0xDD]);
        // Malformed 64-bit box declaring 4 GiB
        seg.extend_from_slice(&1u32.to_be_bytes());
        seg.extend_from_slice(b"mdat");
        seg.extend_from_slice(&(0x1_0000_0000u64).to_be_bytes());
        assert_eq!(extract_mdat_payloads(&seg), vec![0xAA, 0xBB, 0xCC, 0xDD]);
    }
}

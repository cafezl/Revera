use std::borrow::Cow;

/// Extracts the FLAC STREAMINFO slice from an ISOBMFF init segment's `dfLa` box.
pub fn extract_stream_info_slice(init: &[u8]) -> Option<&[u8]> {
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
    init.get(hdr_end..end)
}

/// Extracts the FLAC STREAMINFO block from an ISOBMFF init segment's `dfLa` box.
pub fn extract_stream_info(init: &[u8]) -> Option<Vec<u8>> {
    extract_stream_info_slice(init).map(|s| s.to_vec())
}

#[inline]
fn next_box(seg: &[u8], i: usize) -> Option<(usize, usize, &[u8])> {
    if i + 8 > seg.len() {
        return None;
    }
    let size32 = u32::from_be_bytes([seg[i], seg[i + 1], seg[i + 2], seg[i + 3]]) as u64;
    let (size, hdr): (u64, usize) = if size32 == 1 {
        if i + 16 > seg.len() {
            return None;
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
        return None;
    }
    let box_len = size as usize;
    Some((box_len, hdr, &seg[i + 4..i + 8]))
}

/// Extracts all `mdat` payloads from a fragmented MP4 segment with overflow-safe 32/64-bit box bounds.
/// Borrows directly from `seg` when there is at most one `mdat` box.
pub fn extract_mdat_payloads_cow(seg: &[u8]) -> Cow<'_, [u8]> {
    let mut first: Option<&[u8]> = None;
    let mut i = 0usize;
    while let Some((box_len, hdr, box_type)) = next_box(seg, i) {
        if box_type == b"mdat" {
            let payload = &seg[i + hdr..i + box_len];
            match first {
                None => first = Some(payload),
                Some(prev) => {
                    // Pre-compute total payload length across remaining mdat boxes for a single allocation.
                    let mut total = prev.len() + payload.len();
                    let mut j = i + box_len;
                    while let Some((rem_len, rem_hdr, rem_type)) = next_box(seg, j) {
                        if rem_type == b"mdat" {
                            total += rem_len - rem_hdr;
                        }
                        j += rem_len;
                    }
                    let mut out = Vec::with_capacity(total);
                    out.extend_from_slice(prev);
                    out.extend_from_slice(payload);
                    let mut k = i + box_len;
                    while let Some((rem_len, rem_hdr, rem_type)) = next_box(seg, k) {
                        if rem_type == b"mdat" {
                            out.extend_from_slice(&seg[k + rem_hdr..k + rem_len]);
                        }
                        k += rem_len;
                    }
                    return Cow::Owned(out);
                }
            }
        }
        i += box_len;
    }
    Cow::Borrowed(first.unwrap_or(&[]))
}

/// Concatenates every `mdat` box payload from a fragmented MP4 segment using
/// overflow-safe bounds checks for both 32-bit and 64-bit (`size == 1`) boxes.
pub fn extract_mdat_payloads(seg: &[u8]) -> Vec<u8> {
    extract_mdat_payloads_cow(seg).into_owned()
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

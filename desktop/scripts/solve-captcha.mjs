import { readFileSync } from 'node:fs';

import { decodePng } from './lib/png.mjs';

function toGray(image) {
  const gray = new Float32Array(image.width * image.height);
  for (let index = 0; index < gray.length; index += 1) {
    const offset = index * 4;
    gray[index] =
      0.299 * image.data[offset] +
      0.587 * image.data[offset + 1] +
      0.114 * image.data[offset + 2];
  }
  return gray;
}

function pieceMask(image) {
  const mask = [];
  let minX = image.width;
  let minY = image.height;
  let maxX = -1;
  let maxY = -1;
  for (let y = 0; y < image.height; y += 1) {
    for (let x = 0; x < image.width; x += 1) {
      const alpha = image.data[(y * image.width + x) * 4 + 3];
      if (alpha > 40) {
        mask.push([x, y]);
        minX = Math.min(minX, x);
        minY = Math.min(minY, y);
        maxX = Math.max(maxX, x);
        maxY = Math.max(maxY, y);
      }
    }
  }
  return { mask, maxX, maxY, minX, minY };
}

function normalize(values) {
  let sum = 0;
  for (const value of values) {
    sum += value;
  }
  const mean = sum / values.length;
  let variance = 0;
  for (const value of values) {
    variance += (value - mean) ** 2;
  }
  return { mean, std: Math.sqrt(variance / values.length) };
}

function ncc(
  bgGray,
  bgWidth,
  pieceGray,
  pieceWidth,
  mask,
  x,
  y,
  originX,
  originY,
) {
  const a = [];
  const b = [];
  for (const [px, py] of mask) {
    const bx = x + (px - originX);
    const by = y + (py - originY);
    if (bx < 0 || by < 0 || bx >= bgWidth) {
      continue;
    }
    const bgIndex = by * bgWidth + bx;
    if (bgIndex >= bgGray.length) {
      continue;
    }
    a.push(pieceGray[py * pieceWidth + px]);
    b.push(bgGray[bgIndex]);
  }
  if (a.length < mask.length * 0.6) {
    return -1;
  }
  const na = normalize(a);
  const nb = normalize(b);
  if (na.std === 0 || nb.std === 0) {
    return -1;
  }
  let score = 0;
  for (let index = 0; index < a.length; index += 1) {
    score += ((a[index] - na.mean) / na.std) * ((b[index] - nb.mean) / nb.std);
  }
  return score / a.length;
}

const background = decodePng(readFileSync('/tmp/captcha-original-decoded.png'));
const piece = decodePng(readFileSync('/tmp/captcha-jigsaw.png'));
const bgGray = toGray(background);
const pieceGray = toGray(piece);
const { mask, minX, minY, maxX, maxY } = pieceMask(piece);

const pieceWidth = maxX - minX + 1;
const y = minY;
const candidates = [];
for (let x = 0; x <= background.width - pieceWidth; x += 1) {
  candidates.push({
    score: ncc(
      bgGray,
      background.width,
      pieceGray,
      piece.width,
      mask,
      x,
      y,
      minX,
      minY,
    ),
    x,
  });
}
candidates.sort((left, right) => right.score - left.score);
console.log(
  JSON.stringify({
    background: [background.width, background.height],
    piece: [pieceWidth, maxY - minY + 1],
    pieceBox: [minX, minY, maxX, maxY],
    top: candidates.slice(0, 6),
  }),
);

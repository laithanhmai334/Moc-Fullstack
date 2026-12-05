"""Private HTTP service for YuNet photo screening."""

import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from io import BytesIO
import json
import os
from pathlib import Path
import sys
from threading import BoundedSemaphore

import cv2
from PIL import Image


MAX_BYTES = 2 * 1024 * 1024
MAX_EDGE = 1280
ASSETS = Path(os.environ.get(
    'MOC_SKIN_MODEL_DIR', Path(__file__).resolve().parent.parent.parent / 'Moc_MobileNetV3_Large',
)).resolve()

sys.path.insert(0, str(ASSETS))
from camera_quality import check_frame

request_slots = BoundedSemaphore(4)


class SkinHandler(BaseHTTPRequestHandler):
    timeout = 5

    def log_message(self, *_args):
        # Requests carry face photos. Keep the quality service free of access logs.
        pass

    def respond(self, status, payload):
        body = json.dumps(payload, allow_nan=False).encode('utf-8')
        self.send_response(status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(body)))
        self.send_header('Cache-Control', 'no-store')
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if self.path != '/quality':
            self.respond(404, {'error': 'not_found'})
            return
        if self.headers.get('Content-Type') != 'image/jpeg':
            self.respond(415, {'error': 'invalid_photo'})
            return
        try:
            length = int(self.headers.get('Content-Length', '0'))
        except ValueError:
            length = 0
        if length < 1:
            self.respond(400, {'error': 'invalid_photo'})
            return
        if length > MAX_BYTES:
            self.respond(413, {'error': 'photo_too_large'})
            return

        if not request_slots.acquire(blocking=False):
            self.respond(503, {'error': 'photo_service_busy'})
            return
        try:
            status, result = self.analyze(length)
            self.respond(status, result)
        except (BrokenPipeError, ConnectionResetError):
            pass
        finally:
            request_slots.release()

    def analyze(self, length):
        try:
            body = self.rfile.read(length)
            if len(body) != length:
                return 400, {'error': 'invalid_photo'}
            with Image.open(BytesIO(body), formats=('JPEG',)) as image:
                if max(image.size) > MAX_EDGE:
                    return 413, {'error': 'photo_too_large'}
                image.load()
                return 200, {'status': check_frame(image)}
        except (Image.DecompressionBombError, Image.UnidentifiedImageError, TimeoutError):
            return 400, {'error': 'invalid_photo'}
        except FileNotFoundError:
            return 503, {'error': 'photo_service_unavailable'}
        except OSError:
            return 400, {'error': 'invalid_photo'}
        except (RuntimeError, cv2.error, ValueError, KeyError):
            return 503, {'error': 'photo_service_unavailable'}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8766)
    args = parser.parse_args()
    cv2.setNumThreads(1)
    with ThreadingHTTPServer((args.host, args.port), SkinHandler) as server:
        print(f'Skin photo screening is listening on port {server.server_port}', flush=True)
        server.serve_forever()


if __name__ == '__main__':
    main()

"""
Camera + plate reading test for the ESP32-S3 camera board.

The gate board serves a picture at  http://<board address>/capture . This script fetches it, saves it as
capture.jpg (so you can open it and check the aim, light and focus), and reads the plate from it.
Hold a toy car with its plate facing the camera, then press Enter. Type q + Enter to quit.

Setup (once):   pip install easyocr
Run:            python camera_test.py http://192.168.1.50
                python camera_test.py http://192.168.1.50 --token YOUR_READER_TOKEN     (when READER_TOKEN is set on the board)
                python camera_test.py --file photo.jpg                                  (read a picture you already have)
The board prints its address on the Serial Monitor when it connects to Wi-Fi.
"""
import argparse
import sys
import urllib.error
import urllib.parse
import urllib.request


def fetch(base, token):
    url = base.rstrip("/") + "/capture"
    if token:
        url += "?" + urllib.parse.urlencode({"token": token})
    with urllib.request.urlopen(url, timeout=10) as response:
        return response.read()


def read_plate(reader, image):
    results = reader.readtext(image)           # easyocr accepts the JPEG bytes directly
    return " ".join(r[1] for r in results) or "(nothing read)"


def main():
    parser = argparse.ArgumentParser(description="Fetch a picture from the ESP32-S3 camera and read the plate.")
    parser.add_argument("board", nargs="?", help="the board's address, for example http://192.168.1.50")
    parser.add_argument("--token", default="", help="the READER_TOKEN of the board, if it has one")
    parser.add_argument("--file", help="read this picture instead of asking the board")
    args = parser.parse_args()
    if not args.board and not args.file:
        sys.exit("Give the board's address (http://192.168.1.50) or --file photo.jpg")

    import easyocr
    print("Loading the plate reader (the first run downloads its model)...", flush=True)
    reader = easyocr.Reader(["en"], gpu=False)

    while True:
        try:
            if args.file:
                with open(args.file, "rb") as f:
                    image = f.read()
            else:
                image = fetch(args.board, args.token)
        except (urllib.error.URLError, OSError) as error:
            print("Could not get a picture:", error)
            image = None
        if image:
            with open("capture.jpg", "wb") as f:
                f.write(image)
            print("Saved capture.jpg   Read:", read_plate(reader, image))
        if args.file:
            break
        if input("Enter = take another picture, q = quit: ").strip().lower() == "q":
            break


if __name__ == "__main__":
    main()

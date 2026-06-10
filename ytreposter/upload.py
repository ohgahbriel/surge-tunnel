#!/usr/bin/env python3
"""YouTube video uploader with visibility control."""

import argparse
import os
import sys

import httplib2
from googleapiclient.discovery import build
from googleapiclient.errors import HttpError
from googleapiclient.http import MediaFileUpload
from oauth2client.client import flow_from_clientsecrets
from oauth2client.file import Storage
from oauth2client.tools import run_flow

CLIENT_SECRETS_FILE = "client_secrets.json"
CREDENTIALS_FILE = "upload_credentials.json"
SCOPES = ["https://www.googleapis.com/auth/youtube.upload"]
API_SERVICE_NAME = "youtube"
API_VERSION = "v3"

VISIBILITY_OPTIONS = ("public", "private", "unlisted")


def get_authenticated_service():
    storage = Storage(CREDENTIALS_FILE)
    credentials = storage.get()

    if credentials is None or credentials.invalid:
        flow = flow_from_clientsecrets(CLIENT_SECRETS_FILE, scope=SCOPES)
        credentials = run_flow(flow, storage)

    return build(
        API_SERVICE_NAME,
        API_VERSION,
        http=credentials.authorize(httplib2.Http()),
    )


def upload_video(youtube, args):
    body = {
        "snippet": {
            "title": args.title,
            "description": args.description,
            "tags": args.tags.split(",") if args.tags else [],
            "categoryId": args.category,
        },
        "status": {
            "privacyStatus": args.visibility,
        },
    }

    media = MediaFileUpload(args.file, chunksize=-1, resumable=True)

    request = youtube.videos().insert(
        part=",".join(body.keys()),
        body=body,
        media_body=media,
    )

    print(f"Uploading '{args.title}' as {args.visibility}...")
    response = None
    while response is None:
        status, response = request.next_chunk()
        if status:
            pct = int(status.progress() * 100)
            print(f"  {pct}%", end="\r")

    print(f"\nDone. Video ID: {response['id']}")
    print(f"URL: https://www.youtube.com/watch?v={response['id']}")
    return response["id"]


def main():
    parser = argparse.ArgumentParser(description="Upload a video to YouTube.")
    parser.add_argument("file", help="Path to the video file")
    parser.add_argument("--title", required=True, help="Video title")
    parser.add_argument("--description", default="", help="Video description")
    parser.add_argument("--tags", default="", help="Comma-separated tags")
    parser.add_argument("--category", default="22", help="YouTube category ID (default: 22 = People & Blogs)")
    parser.add_argument(
        "--visibility",
        choices=VISIBILITY_OPTIONS,
        default="private",
        help="Upload visibility: public, private, or unlisted (default: private)",
    )
    args = parser.parse_args()

    if not os.path.exists(args.file):
        print(f"Error: file not found: {args.file}", file=sys.stderr)
        sys.exit(1)

    if not os.path.exists(CLIENT_SECRETS_FILE):
        print(
            f"Error: {CLIENT_SECRETS_FILE} not found.\n"
            "Download it from https://console.cloud.google.com/ under your project's OAuth credentials.",
            file=sys.stderr,
        )
        sys.exit(1)

    try:
        youtube = get_authenticated_service()
        upload_video(youtube, args)
    except HttpError as e:
        print(f"HTTP error {e.resp.status}: {e.content}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()

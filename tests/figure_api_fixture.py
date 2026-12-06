"""Start the real collection-scoped handler on a temporary test store and ephemeral loopback port."""
import json
from pathlib import Path
import sys
from http.server import HTTPServer
from threading import Thread

backend = Path(__file__).resolve().parents[2] / "eigene-ai-rag"
sys.path.insert(0, str(backend / "services/figures-worker"))
from test_figure_store import StoreTests
from figure_analysis import review
from figure_api import handler

fixture = StoreTests()
fixture.setUp()
try:
    fixture.detect()
    fixture.group()
    job = fixture.document
    evidence = job["observations"][0]["attributes"][0]["evidence_id"]
    review(fixture.store, job["job_id"], job["revision"], evidence, "approved", "Desktop-Test")
    other = fixture.store.collection("separate")["collection_id"]
    foreign = fixture.store.create_job(other, [fixture.store.ingest(other, fixture.input)["media_id"]], "other")
    with HTTPServer(("127.0.0.1", 0), handler(fixture.store, fixture.collection, "x" * 40)) as server:
        thread = Thread(target=server.serve_forever)
        thread.start()
        try:
            print(json.dumps({"endpoint":"http://127.0.0.1:" + str(server.server_port),"source":str(fixture.input),
                              "reviewed":job["job_id"],"foreign":foreign["job_id"]}), flush=True)
            sys.stdin.readline()
        finally:
            server.shutdown()
            thread.join()
finally:
    fixture.doCleanups()

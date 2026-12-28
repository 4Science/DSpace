#!/usr/bin/env python3
"""End-to-end validation of the OIDC -> STS -> S3 cache architecture against MinIO.

Covers: positive STS + S3 cache roundtrip, token security checks enforced by MinIO,
policy-claim mapping (consoleAdmin/readwrite/readonly), and known MinIO limits
(issuer/sub/exp/azp gaps, no AWS RoleArn, no AWS trust-policy Condition semantics).

Exit 0 when all enforced checks pass; known gaps are reported as WARN and listed
in the summary. Requires run.sh to have started the local IdP + MinIO.
"""
import hashlib
import os
import subprocess
import sys
import tarfile
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

import idp

BASE = os.path.dirname(os.path.abspath(__file__))
ISS = "http://127.0.0.1:8099"
MINIO = "http://127.0.0.1:9000"
BUCKET = "ci-cache"
SUB = "repo:test/repo:ref:refs/heads/main"
ENV = dict(os.environ,
           AWS_CONFIG_FILE=os.path.join(BASE, "awsconfig"),
           AWS_DEFAULT_REGION="us-east-1",
           AWS_EC2_METADATA_DISABLED="true",
           AWS_ACCESS_KEY_ID="minioadmin",
           AWS_SECRET_ACCESS_KEY="minioadmin")

counts = {"PASS": 0, "FAIL": 0, "WARN": 0}


def record(status, name, detail=""):
    counts[status] += 1
    print(f"{status} {name}" + (f": {detail}" if detail else ""))


def sts(token, role_arn=None, duration=3600):
    data = {"Action": "AssumeRoleWithWebIdentity", "Version": "2011-06-15",
            "WebIdentityToken": token, "DurationSeconds": str(duration)}
    if role_arn:
        data["RoleArn"] = role_arn
    req = urllib.request.Request(MINIO + "/", data=urllib.parse.urlencode(data).encode(), method="POST")
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            code, body = r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        code, body = e.code, e.read().decode()
    creds, err = None, ""
    try:
        root = ET.fromstring(body)
        c = root.find(".//{*}Credentials")
        if c is not None:
            creds = {k: c.findtext("{*}" + k) for k in
                     ("AccessKeyId", "SecretAccessKey", "SessionToken", "Expiration")}
        else:
            err = root.findtext(".//{*}Message") or root.findtext(".//{*}Code") or body[:200]
    except Exception:
        err = body[:200]
    return code, creds, err


def check(name, token, expect_ok, known_gap=False):
    code, creds, err = sts(token)
    accepted = code == 200 and creds is not None
    if known_gap:
        if accepted != expect_ok:
            record("WARN", name, f"known MinIO gap: HTTP {code} accepted={accepted}")
        else:
            record("PASS", name, f"HTTP {code} accepted={accepted} (gap not present)")
        return creds
    ok = accepted == expect_ok
    detail = f"HTTP {code} accepted={accepted}" + ("" if accepted else f" | {err[:160]}")
    record("PASS" if ok else "FAIL", name, detail)
    return creds


def creds_env(creds=None):
    env = dict(ENV)
    if creds:
        env.update(AWS_ACCESS_KEY_ID=creds["AccessKeyId"],
                   AWS_SECRET_ACCESS_KEY=creds["SecretAccessKey"],
                   AWS_SESSION_TOKEN=creds["SessionToken"])
    return env


def s3(args, creds=None, stdin=None):
    p = subprocess.run(["aws", "--endpoint-url", MINIO, "s3"] + args,
                       env=creds_env(creds), input=stdin, capture_output=True, text=True)
    return p.returncode, (p.stdout + p.stderr).strip()


def alt_key():
    path = os.path.join(BASE, "alt_key.pem")
    if not os.path.exists(path):
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric import rsa
        k = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        with open(path, "wb") as f:
            f.write(k.private_bytes(serialization.Encoding.PEM,
                                    serialization.PrivateFormat.PKCS8,
                                    serialization.NoEncryption()))
    return path


print("=== 1. Flusso positivo e cache roundtrip ===")
tok = idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "consoleAdmin")
admin = check("valid token (aud string, consoleAdmin)", tok, True)
if not admin:
    record("FAIL", "cache roundtrip", "no temporary credentials from valid token")
else:
    with tempfile.TemporaryDirectory() as td:
        src = os.path.join(td, "src")
        os.makedirs(os.path.join(src, "dspace-api", "target", "classes"))
        payload = os.path.join(src, "dspace-api", "target", "classes", "CacheProbe.class")
        with open(payload, "wb") as f:
            f.write(os.urandom(1 << 20) + b"dspace-incremental-cache")
        archive = os.path.join(td, "cache.tar.gz")
        with tarfile.open(archive, "w:gz") as tf:
            tf.add(src, arcname=".")
        h1 = hashlib.sha256(open(archive, "rb").read()).hexdigest()
        rc, out = s3(["cp", archive, f"s3://{BUCKET}/dspace-api/cache.tar.gz"], admin)
        record("PASS" if rc == 0 else "FAIL", "cache upload with temp creds",
               "OK" if rc == 0 else out[:160])
        dst_archive = os.path.join(td, "restored.tar.gz")
        rc2, out2 = s3(["cp", f"s3://{BUCKET}/dspace-api/cache.tar.gz", dst_archive], admin)
        h2 = hashlib.sha256(open(dst_archive, "rb").read()).hexdigest() if rc2 == 0 and os.path.exists(dst_archive) else ""
        ok = rc == 0 and rc2 == 0 and h1 == h2
        record("PASS" if ok else "FAIL", "cache download + sha256 match with temp creds",
               f"sha256={h1[:12]}..." if ok else f"rc={rc2} {out2[:120]}")
        restored = os.path.join(td, "restored")
        os.makedirs(restored)
        ok_extract = False
        if rc2 == 0:
            with tarfile.open(dst_archive, "r:gz") as tf:
                tf.extractall(restored)
            ok_extract = open(os.path.join(restored, "dspace-api", "target", "classes",
                                           "CacheProbe.class"), "rb").read() == open(payload, "rb").read()
        record("PASS" if ok_extract else "FAIL", "cache extract content match")

print("\n=== 2. Token/STS: casi positivi e negativi enforced ===")
check("aud array containing sts.amazonaws.com", idp.mint(ISS, ["other", "sts.amazonaws.com"], SUB, 600, "consoleAdmin"), True)
check("azp matching Client ID", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "consoleAdmin", extra={"azp": "sts.amazonaws.com"}), True)
check("policy list (readwrite,readonly)", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "readwrite,readonly"), True)
check("expired token", idp.mint(ISS, "sts.amazonaws.com", SUB, -120, "consoleAdmin"), False)
check("not-yet-valid token (nbf future)", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "consoleAdmin", extra={"nbf": int(time.time()) + 3600}), False)
check("wrong audience string", idp.mint(ISS, "evil-aud", SUB, 600, "consoleAdmin"), False)
check("wrong audience array", idp.mint(ISS, ["evil-aud"], SUB, 600, "consoleAdmin"), False)
check("bad signature (other RSA key)", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "consoleAdmin", alt_key()), False)
check("missing policy claim", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, None), False)
check("undefined policy", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "doesnotexist"), False)
check("missing sub claim", idp.mint(ISS, "sts.amazonaws.com", "", 600, "consoleAdmin", include_sub=False), False)
check("garbage token", "not.a.jwt", False)
check("HS256 token", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJodHRwOi8vMTI3LjAuMC4xOjgwOTkiLCJhdWQiOiJzdHMuYW1hem9uYXdzLmNvbSIsInN1YiI6InRlc3QiLCJleHAiOjQxMDI0NDQ4MDB9.invalidsig", False)
check("alg=none unsigned token", idp.unsigned_token({"iss": ISS, "aud": "sts.amazonaws.com", "sub": SUB, "exp": int(time.time()) + 600, "policy": "consoleAdmin"}), False)
check("missing kid header", __import__("jwt").encode({"iss": ISS, "aud": "sts.amazonaws.com", "sub": SUB, "iat": int(time.time()), "exp": int(time.time()) + 600, "policy": "consoleAdmin"}, idp.load_key(), algorithm="RS256"), False)
code, creds, err = sts(idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "consoleAdmin"),
                       role_arn="arn:aws:iam::123456789012:role/ci")
ok = code != 200 and creds is None
record("PASS" if ok else "FAIL", "AWS-style RoleArn parameter rejected (MinIO has no AWS roles)",
       f"HTTP {code} | {err[:120]}")

# far-future exp: credentials must be capped by DurationSeconds (3600s)
tok_far = idp.mint(ISS, "sts.amazonaws.com", SUB, 10 * 365 * 86400, "consoleAdmin")
code, creds, err = sts(tok_far, duration=3600)
if code == 200 and creds:
    exp = datetime.strptime(creds["Expiration"], "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)
    life = (exp - datetime.now(timezone.utc)).total_seconds()
    ok = 0 < life <= 3660
    record("PASS" if ok else "FAIL", "far-future exp capped to DurationSeconds",
           f"credential lifetime={int(life)}s")
else:
    record("FAIL", "far-future exp capped to DurationSeconds", f"HTTP {code} {err[:140]}")

print("\n=== 3. Policy claim mapping e permessi S3 ===")
rc, out = s3(["cp", "-", f"s3://{BUCKET}/readonly-probe"], stdin="readonly-probe-payload\n")
record("PASS" if rc == 0 else "FAIL", "admin temp creds can write probe object", "OK" if rc == 0 else out[:160])

for policy, can_put in (("readonly", False), ("readwrite", True)):
    code, creds, err = sts(idp.mint(ISS, "sts.amazonaws.com", SUB, 600, policy))
    if code != 200 or not creds:
        record("FAIL", f"policy {policy}: STS", f"HTTP {code} {err[:140]}")
        continue
    rc_get, out_get = s3(["cp", f"s3://{BUCKET}/readonly-probe", "-"], creds)
    record("PASS" if rc_get == 0 and "readonly-probe-payload" in out_get else "FAIL",
           f"policy {policy}: get allowed", f"rc={rc_get}")
    rc_put, out_put = s3(["cp", "-", f"s3://{BUCKET}/probe-{policy}"], creds, stdin="x\n")
    ok_put = rc_put == 0
    if can_put:
        record("PASS" if ok_put else "FAIL", f"policy {policy}: put allowed", f"rc={rc_put}")
    else:
        denied = rc_put != 0 and "AccessDenied" in out_put
        record("PASS" if denied else "FAIL", f"policy {policy}: put denied", f"rc={rc_put}")

print("\n=== 4. Gap noti di MinIO (limiti architettura, WARN) ===")
check("wrong issuer (same JWKS key)", idp.mint("http://evil.example", "sts.amazonaws.com", SUB, 600, "consoleAdmin"), False, known_gap=True)
check("token without exp claim", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "consoleAdmin", include_exp=False), False, known_gap=True)
check("azp mismatching Client ID while aud is valid", idp.mint(ISS, "sts.amazonaws.com", SUB, 600, "consoleAdmin", extra={"azp": "other"}), False, known_gap=True)
check("arbitrary sub with policy=consoleAdmin (no repo/branch enforcement)", idp.mint(ISS, "sts.amazonaws.com", "evil-sub", 600, "consoleAdmin"), False, known_gap=True)

print(f"\nRESULT: {counts['PASS']} PASS, {counts['FAIL']} FAIL, {counts['WARN']} WARN "
      f"({'ALL ENFORCED CHECKS PASS' if counts['FAIL'] == 0 else 'FAILURES'})")
print("WARN = limiti noti di MinIO 2025-05 (non bloccanti per il flusso, da coprire con AWS reale): "
      "issuer non verificato, exp non obbligatorio, azp ignorato se aud valido, "
      "nessuna restrizione repo/branch (sub) lato STS, niente RoleArn/Condition/trust policy AWS.")
sys.exit(0 if counts["FAIL"] == 0 else 1)

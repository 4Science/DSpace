#!/usr/bin/env python3
"""Local OIDC provider for MinIO STS validation tests (loopback HTTP only).

Free test fixture: generates its own RSA key, serves discovery + JWKS and mints
RS256 tokens with configurable claims (including intentionally invalid ones).

Usage:
  idp.py serve PORT ISSUER
  idp.py mint ISSUER AUD SUB [exp_offset] [policy] [keyfile]
"""
import base64
import json
import os
import sys
import time
from http.server import BaseHTTPRequestHandler, HTTPServer

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
import jwt

BASE = os.path.dirname(os.path.abspath(__file__))
KEYFILE = os.path.join(BASE, "key.pem")


def load_key(path=KEYFILE):
    if not os.path.exists(path):
        k = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        with open(path, "wb") as f:
            f.write(k.private_bytes(
                serialization.Encoding.PEM,
                serialization.PrivateFormat.PKCS8,
                serialization.NoEncryption(),
            ))
    with open(path, "rb") as f:
        return serialization.load_pem_private_key(f.read(), password=None)


def _b64u(n):
    b = n.to_bytes((n.bit_length() + 7) // 8, "big")
    return base64.urlsafe_b64encode(b).decode().rstrip("=")


def jwks():
    key = load_key()
    pub = key.public_key().public_numbers()
    return {"keys": [{"kty": "RSA", "kid": "test-key", "use": "sig", "alg": "RS256",
                      "n": _b64u(pub.n), "e": _b64u(pub.e)}]}


class Handler(BaseHTTPRequestHandler):
    issuer = ""

    def do_GET(self):
        if self.path == "/.well-known/openid-configuration":
            body = {
                "issuer": self.issuer,
                "jwks_uri": self.issuer + "/jwks",
                "subject_types_supported": ["public"],
                "id_token_signing_alg_values_supported": ["RS256"],
            }
        elif self.path == "/jwks":
            body = jwks()
        else:
            self.send_response(404)
            self.end_headers()
            return
        data = json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


def serve(port, issuer):
    Handler.issuer = issuer
    HTTPServer(("127.0.0.1", port), Handler).serve_forever()


def mint(issuer, aud, sub, exp_offset=600, policy=None, keyfile=KEYFILE,
         extra=None, include_exp=True, include_sub=True):
    key = load_key(keyfile)
    now = int(time.time())
    claims = {"iss": issuer, "aud": aud, "iat": now}
    if include_exp:
        claims["exp"] = now + exp_offset
    if include_sub:
        claims["sub"] = sub
    if policy is not None:
        claims["policy"] = policy
    if extra:
        claims.update(extra)
    return jwt.encode(claims, key, algorithm="RS256", headers={"kid": "test-key"})


def unsigned_token(claims, alg="none"):
    def enc(obj):
        return base64.urlsafe_b64encode(json.dumps(obj).encode()).decode().rstrip("=")
    return enc({"alg": alg, "typ": "JWT"}) + "." + enc(claims) + "."


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "serve":
        serve(int(sys.argv[2]), sys.argv[3])
    elif cmd == "mint":
        issuer, aud, sub = sys.argv[2], sys.argv[3], sys.argv[4]
        exp_offset = int(sys.argv[5]) if len(sys.argv) > 5 else 600
        policy = sys.argv[6] if len(sys.argv) > 6 and sys.argv[6] != "-" else None
        keyfile = sys.argv[7] if len(sys.argv) > 7 else KEYFILE
        print(mint(issuer, aud, sub, exp_offset, policy, keyfile))

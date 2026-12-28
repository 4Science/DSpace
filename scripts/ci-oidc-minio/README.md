# Validazione locale OIDC → STS → S3 (MinIO)

Verifica in locale, senza chiavi reali, l'architettura della cache remota keyless:
token OIDC → `AssumeRoleWithWebIdentity` → credenziali temporanee → upload/download
di un archivio cache su S3.

Requisiti: `python3` con `PyJWT` e `cryptography`, AWS CLI v2 (`aws`), Docker (per
estrarre il binario MinIO da `bitnamilegacy/minio:latest`; in alternativa
`MINIO_BIN=/percorso/minio`). MinIO non è più pubblicato su Docker Hub e `dl.min.io`
risponde 410 (verificato 2026-12).

```bash
./run.sh    # avvia IdP 127.0.0.1:8099 + MinIO 127.0.0.1:9000, esegue validate.py, poi ferma tutto
```

File:
- `idp.py`: IdP OIDC HTTP loopback (discovery + JWKS, JWT RS256 con claim configurabili).
- `validate.py`: suite di validazione (esito: `26 PASS, 0 FAIL, 4 WARN`).
- `run.sh`: entrypoint riproducibile (crea bucket `ci-cache`, configura MinIO, lancia i test).
- `minio`, `data/`, log, `key.pem`, `alt_key.pem`, `awsconfig`, pid sono generati e
  ignorati da git (`.gitignore`).

## Scenari coperti

### 1. Flusso positivo e cache roundtrip
- Token valido (`aud=sts.amazonaws.com`, `sub=repo:test/repo:ref:refs/heads/main`,
  `policy=consoleAdmin`) → STS 200 con credenziali temporanee.
- Upload di un `cache.tar.gz` (1 MB + payload deterministico) con credenziali
  temporanee, download, confronto `sha256`, estrazione e confronto contenuto: **OK**.
- `aud` come array contenente `sts.amazonaws.com`: accettato.
- `azp` uguale al Client ID: accettato.
- `policy` multipla (`readwrite,readonly`): accettata.
- `exp` molto futuro: credenziali STS limitate a `DurationSeconds` (3600 s → vita
  misurata 3599 s), non all'`exp` del token.

### 2. Token/STS rifiutati da MinIO
Token scaduto (`Token is expired`), token non ancora valido `nbf` futuro
(`Token is not valid yet`), `aud` errata (stringa o array), firma con altra chiave
RSA, claim `policy` mancante, policy inesistente, `sub` mancante, token malformato,
HS256, `alg=none` senza firma, header `kid` mancante, `RoleArn` stile AWS
(MinIO non ha ruoli AWS: `RoleARN parse err: invalid ARN - bad partition field`).

### 3. Policy claim mapping e permessi S3
- `policy=consoleAdmin`: put/get OK.
- `policy=readonly`: get OK, put negato (`AccessDenied`).
- `policy=readwrite`: get + put OK.
- `policy` mancante/inesistente: STS rifiuta, nessuna credenziale emessa.

## Limiti noti di MinIO DEVELOPMENT.2025-05-24 (WARN, non bloccanti per il flusso)

1. **Issuer non verificato**: token con `iss=http://evil.example` firmato con la
   stessa chiave JWKS del provider configurato viene accettato.
2. **`exp` non obbligatorio**: token senza claim `exp` viene accettato (le credenziali
   STS restano limitate a `DurationSeconds`, ~1 h).
3. **`azp` ignorato se `aud` è valido**: `azp` errato con `aud` corretto viene accettato;
   l'`aud` errata invece viene rifiutata.
4. **Nessuna restrizione su `sub`/repo/branch**: qualunque `sub` con
   `policy=consoleAdmin` ottiene accesso pieno. La restrizione repo/branch va imposta
   prima dello STS (es. policy dedicata per provider/rifiuto a monte) oppure su AWS con
   trust policy/Condition sul `sub`.
5. **Modello IAM diverso da AWS**: MinIO non usa `RoleArn`, non valuta trust policy né
   `Condition` AWS; il mapping avviene solo tramite claim `policy` → policy MinIO.
   La semantica `sub`/`issuer`/Condition va confermata su AWS reale.

In sintesi MinIO valida firma, `exp` (se presente), `nbf`, `aud`, `sub` (presenza),
`policy` e `kid`; **non** valida issuer, obbligatorietà di `exp`, `azp`, e non applica
restrizioni repo/branch. Questi ultimi punti sono i limiti da coprire con AWS reale
o con controlli applicativi lato CI prima di emettere il token.

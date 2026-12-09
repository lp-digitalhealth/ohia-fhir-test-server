# Security

This repository holds a **test server** and its documentation. It is run with **synthetic data only**; no real patient data belongs in it or on a server built from it.

- **Report a vulnerability** in the code or the deployment files privately, through **Security, Report a vulnerability** on the repository's GitHub page. Please do not open a public issue for it.
- **Never publish** a server's address together with its access token, a private key, or the `deploy/.env` file. If a token may have leaked, the organizer rotates it (see [`deploy/README.md`](deploy/README.md)).
- The shared bearer token is an interim measure (see [`docs/working-together/PLAN.md`](docs/working-together/PLAN.md), decisions S1 and S2). Treat anything behind it as readable and writable by everyone who holds it.

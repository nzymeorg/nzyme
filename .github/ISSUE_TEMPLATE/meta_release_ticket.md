---
name: Meta Release Ticket
about: A meta ticket that holds all information related to an Nzyme release.
title: 'Version [version] Meta Release Ticket'
labels: ''
assignees: ''

---
* *Requires all nodes to be shut down during upgrade*: 🟢 No / ⚠️ Yes (Update `nzyme-node` upgrade procedure below)

[Release Announcement - TODO](https://www.example.org/)

### Security Fixes

*

### Breaking Changes

*

### Other Notes

*

### New Optional Configuration Parameters

*

### Upgrade Procedure

**`nzyme-node`**

If you are upgrading from a previous version, you can simply run `dpkg -i` on the new release
package, execute database migrations and restart the `nzyme-node` service. Always upgrade
`nzyme-node` before `nzyme-tap` unless instructed otherwise:

##### Debian-based systems:

```
sudo systemctl stop nzyme
sudo dpkg -i [nzyme-node].deb
sudo nzyme --migrate-database
sudo systemctl daemon-reload
sudo systemctl start nzyme
```

If the `nzyme-node` process does not come back up, check the latest log entries of the service
for any errors:

```
sudo journalctl -fu nzyme
```

If this does not show any errors, the process was launched, but failed later in the process, and
after it initialized its own logging subsystems. In that case, check the log file directly:

```
sudo tail -n 200 -f /var/log/nzyme/nzyme.log
```

**`nzyme-tap`**

If you are upgrading from a previous version, you can simply run `dpkg -i` on the new release
package and restart the `nzyme-tap` service. Always upgrade `nzyme-node` before `nzyme-tap`
unless instructed otherwise.

##### Debian-based systems:

```
sudo systemctl stop nzyme-tap
sudo dpkg -i [nzyme-tap].deb
sudo systemctl daemon-reload
sudo systemctl start nzyme-tap
```

If the `nzyme-tap` process does not come back up, check the latest log entries of the service
for any errors:

```
sudo journalctl -fu nzyme-tap
```

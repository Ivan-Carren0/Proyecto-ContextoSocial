package cl.entrenos.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "app_bootstrap_lock")
public class BootstrapLock {

    @Id
    @Column(name = "lock_key", length = 40)
    private String lockKey;

    protected BootstrapLock() {
    }
}

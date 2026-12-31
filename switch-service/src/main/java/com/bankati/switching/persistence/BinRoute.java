package com.bankati.switching.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "bin_routes")
public class BinRoute {

    @Id
    private String bin;
    @Column(name = "issuer_name")
    private String issuerName;
    @Column(name = "base_url")
    private String baseUrl;

    public String getBaseUrl() {
        return baseUrl;
    }
}

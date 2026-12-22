package io.github.hcen229.hyperosfcmfix;

interface IPrivilegedService {
    void destroy() = 16777114;
    String request(String requestJson) = 1;
}

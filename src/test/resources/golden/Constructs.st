"Not a model of the paper: a script that uses the constructs that Models 1 to 4 leave out, with
 arbitrary values. It has renamed concerns, inflows and outflows, equations with a negated factor, a
 negated term and a denominator, nested sums, a two-way topology, a weighted connection matrix, and
 entry values. GoldenTrajectoriesTest replaces the lines of the solver and of the horizon (to:)."

KModel Epidemic
    attribute: #(status in (S I R));
    entry: #(S);
    parameters: #(beta contact lambda duration nu immunity mu);
    lambda: #(beta*I/N);
    nu: #(1/(365*immunity));
    equations: #(
         S:t = -lambda*S + nu*R + mu*N - mu*S.
         I:t = lambda*S - I/duration - mu*I.
         R:t = -(nu*R) + I/duration - mu*R).

KModel Migration
    attribute: #(species in (human bird)); inherited;
    parameters: #(arrival mu);
    transitions: #(
        Empty -- arrival --> bird.
        bird -- mu --> Empty).

KModel Place
    attribute: #(zone in (range 1 4)); inherited;
    parameters: #(rho);
    topology: #(ring twoWay);
    transitionRate: #(rho).

KModel Vaccination
    attribute: #(dose in (range 0 1));
    entry: #(0);
    parameters: #(omega susceptibility);
    connectionMatrix: #(#(0 1) #(0.25 0));
    transitionRate: #(omega).

Composition Seasonal
    model: 'Epidemic' renaming: #((status health) (S naive) (mu turnover));
    model: 'Migration';
    model: 'Place';
    model: 'Vaccination' renaming: #((0 none) (1 full)).

Scenario Scr1
    on: 'Seasonal';
    var: #((k in species) (i in species) (p in zone) (q in zone) (d in dose));
    turnover_species: #(0.0000365 0.00137);
    beta_ki: #(#(0.2 0.025) #(0 0.5));
    contact_pq: #(#(0.7 0.1 0.1 0.1) #(0.1 0.7 0.1 0.1) #(0.1 0.1 0.7 0.1) #(0.1 0.1 0.1 0.7));
    lambda_kpd: #(susceptibility_d*(1 + 0.3*cos(0.0172*t))
        *sum_ (i in species) sum_ (q in zone) beta_ki*contact_pq*I_iq/N_iq);
    duration_species: #(5 4.3);
    immunity: 1;
    arrival_zone: #(20 0 5 0);
    mu: 0.002;
    rho_species_zone: #(#(0.01 0.02 0.01 0.02) #(0.05 0.05 0.1 0.1));
    omega_species: #(0.004 0);
    susceptibility_dose: #(1 0.2);
    naive_species_zone_none: #(#(5000 4000 3000 2000) #(2000 2000 2000 2000));
    naive_bird_2_none: 1900;
    I_bird_2_none: 100.

Simulation SeasonalSim
    solver: 'rungeKutta';
    scenario: 'Scr1';
    from: 0;
    to: 1500;
    step: 1.

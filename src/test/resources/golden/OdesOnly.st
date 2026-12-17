"Not a model of the paper: equations that are not in flow form, with arbitrary values. The treatment
 saturates when many are infectious, so a term of I has a sum in its denominator. The concern keeps
 its equations, under their new names, and has no transitions."

KModel Epidemic
    attribute: #(status in (S I R));
    parameters: #(beta lambda treatment capacity nu);
    lambda: #(beta*I/N);
    equations: #(
         S:t = -lambda*S + nu*R.
         I:t = lambda*S - treatment*I/(1 + I/capacity).
         R:t = treatment*I/(1 + I/capacity) - nu*R).

KModel Place
    attribute: #(zone in (north south));
    parameters: #(rho);
    topology: #(line);
    transitionRate: #(rho).

Composition Saturated
    model: 'Epidemic' renaming: #((I ill) (beta contagion));
    model: 'Place'.

Scenario Scr1
    on: 'Saturated';
    contagion_zone: #(0.4 0.3);
    treatment: 0.2;
    capacity: 500;
    nu: 0.01;
    rho: 0.02;
    S_zone: #(9900 5000);
    ill_north: 100.

Simulation SaturatedSim
    solver: 'rungeKutta';
    scenario: 'Scr1';
    from: 0;
    to: 1500;
    step: 1.

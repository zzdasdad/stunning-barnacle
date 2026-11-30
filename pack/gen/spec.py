"""Shared numbers for the AppleRoulette asset generator.

Everything is expressed in Blockbench model units (16 units = one block), y up,
with the table standing on y = 0 and its axis on x = z = 0. Angles written as
"cw" are clockwise when the table is seen from above with north (-z) at the top,
which is also how the top-view textures are painted.
"""
import math

MODEL_NAME = 'appleroulette_table'
NAMESPACE = 'appleroulette'

# European single-zero wheel, clockwise.
WHEEL = [0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5,
         24, 16, 33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26]
RED = {1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36}
STEP = 360.0 / len(WHEEL)

# Outside bets printed on the felt, clockwise from north, 40 degrees each.
OUTSIDE = ['low', 'even', 'red', 'black', 'odd', 'high', 'dozen1', 'dozen2', 'dozen3']
OUTSIDE_STEP = 360.0 / len(OUTSIDE)

# --- table ---------------------------------------------------------------
FOOT_R, FOOT_Y1 = 11.0, 1.4
COLUMN_R, COLUMN_Y1 = 4.3, 10.4
APRON_R, APRON_Y1 = 15.5, 11.6            # disc under the slab
SLAB_R, TOP_Y = 24.0, 14.0                 # slab top = felt level
RIM_IN, RIM_OUT, RIM_Y1 = 21.0, 24.4, 15.7

# --- felt print ----------------------------------------------------------
OUT_R0, OUT_R1 = 14.4, 16.6                # outside-bet ring
NUM_R0, NUM_R1 = 16.8, 20.5                # number ring (same order as the wheel)
OUT_CHIP_R = (OUT_R0 + OUT_R1) / 2
NUM_CHIP_R = (NUM_R0 + NUM_R1) / 2

# --- wheel ---------------------------------------------------------------
BOWL_IN, BOWL_OUT, BOWL_Y1 = 12.5, 13.8, 16.9
BOWL_FLOOR_Y = 15.0
WHEEL_R, WHEEL_Y = 10.0, 15.3
W_NUM_R0, W_NUM_R1 = 7.4, 9.6              # numbers on the wheel
W_POCKET_R0, W_POCKET_R1 = 5.2, 7.4        # pockets under the numbers
CONE_R = 5.2
BALL = 1.2
BALL_POCKET_R = 6.3
BALL_TRACK_R = 11.3
BALL_POCKET_Y = WHEEL_Y + BALL / 2
BALL_TRACK_Y = BOWL_FLOOR_Y + BALL / 2

# --- spin animation ------------------------------------------------------
SPIN_LENGTH = 9.0                          # seconds, multiples of 0.05 only
SPIN_T1 = 6.0                              # ball leaves the track
SPIN_T2 = 7.6                              # ball is locked in its pocket
WHEEL_TURNS = 2                            # full turns of the wheel during a spin
WHEEL_EASE = 2.2
BALL_START_CW = 300.0                      # where the ball is thrown in, clockwise from north
BALL_MIN_TRAVEL = 2520.0                   # at least seven laps on the track
BALL_EASE = 1.6                            # start speed / mean speed on the track
DROP_EASE = 2.0
TURN_LENGTH = 24.0                         # idle rotation: one turn, seconds


def cw_point(radius, cw_deg):
    """Model (x, z) of a point at the given clockwise angle from north."""
    a = math.radians(cw_deg)
    return radius * math.sin(a), -radius * math.cos(a)


def colour_of(number):
    return 'green' if number == 0 else ('red' if number in RED else 'black')
